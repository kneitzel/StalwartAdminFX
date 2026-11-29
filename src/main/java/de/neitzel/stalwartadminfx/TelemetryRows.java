package de.neitzel.stalwartadminfx;

import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot;
import de.neitzel.net.jmap.stalwart.management.TelemetrySnapshot.Source;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Translates passive source observations into display rows scoped to one active profile. */
final class TelemetryRows {
    /** Creates an empty observation set without preceding counter samples. */
    TelemetryRows() {}
    /**
     * One display sample, with source measurement time independent of local observation time.
     *
     * @param sequence local arrival order, unique even for identical events
     * @param measured source timestamp, null if the exporter omitted it
     * @param observed local receipt time
     * @param node endpoint and, if available, its numeric node ID
     * @param title event or series name
     * @param details original projected fields for inspection
     * @param rate derived per-second rate for two comparable cumulative observations, null
     *     otherwise
     * @param queue positively identified queue object, empty when no correlation is known
     */
    public record Row(
            long sequence,
            Instant measured,
            Instant observed,
            String node,
            String title,
            String details,
            Double rate,
            String queue) {
        /**
         * Supplies a numeric sort key independent of the timestamp's localized rendering.
         * @return measured epoch seconds with nanosecond precision, or null if omitted
         */
        public BigDecimal measuredSeconds() {
            return epochSeconds(measured);
        }

        /**
         * Supplies the numeric receipt time to the grid.
         * @return observed epoch seconds with nanosecond precision
         */
        public BigDecimal observedSeconds() {
            return epochSeconds(observed);
        }

        /**
         * Converts the full Instant range without truncating to milliseconds.
         * @param instant measurement or receipt time, possibly absent
         * @return seconds since the epoch including the fractional second, or null
         */
        private static BigDecimal epochSeconds(Instant instant) {
            return instant == null ? null : BigDecimal.valueOf(instant.getEpochSecond())
                    .add(BigDecimal.valueOf(instant.getNano(), 9));
        }
    }

    /**
     * Baseline for computing the change in one cumulative metric.
     * @param value last finite counter reading
     * @param at measurement time used as the start of the rate interval
     */
    private record Sample(double value, Instant at) {}

    /** Next display key within the lifetime of this telemetry tool. */
    private long nextSequence;

    /** Previous readings indexed by source, node, series name and labels. */
    private final Map<List<String>, Sample> counters = new HashMap<>();

    /** Clears counter baselines after a profile switch or stream gap. */
    void reset() {
        counters.clear();
    }

    /**
     * Projects measurements in the chosen time window, endpoint/node and queue context.
     *
     * @param snap authenticated source observation
     * @param window visible history relative to local observation time
     * @param node optional exact endpoint or wire node identifier
     * @param queue optional queue ID used for the source query
     * @return visible measurements in source order
     */
    List<Row> select(TelemetrySnapshot snap, Duration window, String node, String queue) {
        var rows = new ArrayList<Row>();
        var readings = new HashMap<List<String>, Sample>();
        for (var data : snap.rows()) {
            String nodeId = text(data, "nodeId");
            if (!node.isEmpty() && !node.equals(nodeId) && !node.equals(snap.node())) continue;
            Instant measured = measured(data.get("timestamp"), snap.source());
            if (measured != null && measured.isBefore(snap.observedAt().minus(window))) continue;
            String name = first(data, "event", "metric", "name", "type", "id");
            String displayNode = nodeId.isEmpty() ? snap.node() : snap.node() + " · " + nodeId;
            String value = first(data, "value", "count");
            Double rate = null;
            if ((snap.source() == Source.PROMETHEUS && "counter".equals(data.get("kind")))
                    || (snap.source() == Source.LIVE_METRICS
                            && "Counter".equals(data.get("@type")))) {
                var key = List.of(snap.source().name(), displayNode, name, text(data, "labels"));
                try {
                    var sample =
                            new Sample(
                                    Double.parseDouble(value),
                                    measured == null ? snap.observedAt() : measured);
                    if (Double.isFinite(sample.value())) {
                        var previous = counters.get(key);
                        if (previous != null
                                && sample.at().isAfter(previous.at())
                                && sample.value() >= previous.value()) {
                            var elapsed = Duration.between(previous.at(), sample.at());
                            double perSecond =
                                    (sample.value() - previous.value())
                                            / (elapsed.getSeconds() + elapsed.getNano() / 1e9);
                            if (Double.isFinite(perSecond)) rate = perSecond;
                        }
                        readings.put(key, sample);
                    }
                } catch (NumberFormatException ignored) {
                    /* Non-numeric samples have no rate. */
                }
            }
            String related =
                    snap.source() == Source.TRACE && !queue.isEmpty()
                            ? queue
                            : queueReference(data);
            if (!queue.isEmpty() && !queue.equals(related)) continue;
            rows.add(
                    new Row(
                            nextSequence++,
                            measured,
                            snap.observedAt(),
                            displayNode,
                            name,
                            data.toString(),
                            rate,
                            related));
        }
        counters.clear();
        counters.putAll(readings);
        return List.copyOf(rows);
    }

    /**
     * Returns the wire field as display text, preserving missing fields as empty.
     *
     * @param data projected registry or exporter fields
     * @param field wire field name
     * @return plain value or empty string
     */
    private static String text(Map<String, Object> data, String field) {
        return Objects.toString(data.get(field), "");
    }

    /**
     * Chooses the first supplied source-specific display field.
     *
     * @param data projected source values
     * @param fields preferred wire field names
     * @return the first populated field or empty text
     */
    private static String first(Map<String, Object> data, String... fields) {
        for (var field : fields) if (data.get(field) != null) return text(data, field);
        return "";
    }

    /**
     * Parses RFC 3339 measurements or the optional Prometheus text/OpenMetrics sample time.
     *
     * @param raw source timestamp
     * @param source source and format of the timestamp
     * @return measurement time, or null if missing or unparseable
     */
    private static Instant measured(Object raw, Source source) {
        if (raw == null) return null;
        try {
            if (source == Source.PROMETHEUS) {
                var stamp = new BigDecimal(raw.toString());
                // Current epoch milliseconds from Prometheus text, seconds from OpenMetrics.
                return Instant.ofEpochMilli(
                        (stamp.abs().compareTo(BigDecimal.valueOf(100_000_000_000L)) >= 0
                                        ? stamp
                                        : stamp.movePointRight(3))
                                .longValueExact());
            }
            return Instant.parse(raw.toString());
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /** Stalwart's wire alphabet for encoding unsigned queue IDs. */
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz792013";
    /** Matches a complete queueId key and its quoted or unquoted token in a log entry. */
    private static final Pattern LOG_QUEUE =
            Pattern.compile(
                    "(?<![A-Za-z0-9_])queueId\\s*=\\s*(?:\"([a-z0-9]+)\"|([a-z0-9]+))(?=$|[,\\s])");

    /**
     * Converts Stalwart 1.2.1's base32 queue object ID to the unsigned number logged by tracers.
     *
     * @param id registry queue object ID
     * @return decimal ID, or the original token if it is not decodable
     */
    static String logQueue(String id) {
        if (id.isEmpty() || id.length() > 13) return id;
        BigInteger value = BigInteger.ZERO;
        for (int i = 0; i < id.length(); i++) {
            int digit = ALPHABET.indexOf(id.charAt(i));
            if (digit < 0) return id;
            value = value.shiftLeft(5).add(BigInteger.valueOf(digit));
        }
        return value.bitLength() <= 64 ? value.toString() : id;
    }

    /**
     * Maps a tracer's unsigned numeric queue key back to the authenticated queue editor address.
     *
     * @param raw unsigned numeric field or wire queue identifier
     * @return registry ID or empty string when invalid
     */
    private static String encoded(Object raw) {
        if (raw == null) return "";
        String value = raw.toString();
        if (!value.matches("[0-9]{1,20}")) return value.matches("[a-z0-9]{1,13}") ? value : "";
        BigInteger n = new BigInteger(value);
        if (n.bitLength() > 64) return "";
        var result = new StringBuilder();
        do {
            result.append(ALPHABET.charAt(n.intValue() & 31));
            n = n.shiftRight(5);
        } while (n.signum() != 0);
        return result.reverse().toString();
    }

    /**
     * Extracts only named queue keys; unrelated numbers, IDs and addresses cannot establish
     * correlation.
     *
     * @param row projected log or trace event
     * @return identified registry queue ID or empty string
     */
    private static String queueReference(Map<String, Object> row) {
        var log = LOG_QUEUE.matcher(text(row, "details"));
        if (log.find()) return encoded(log.group(1) == null ? log.group(2) : log.group(1));
        if (row.get("queueId") != null) return encoded(row.get("queueId"));
        if (row.get("keyValues") instanceof List<?> keys)
            for (var entry : keys) {
                if (entry instanceof Map<?, ?> key
                        && "queueId".equals(key.get("key"))
                        && key.get("value") instanceof Map<?, ?> val)
                    return encoded(val.get("value"));
            }
        if (row.get("events") instanceof List<?> events)
            for (var event : events) {
                if (event instanceof Map<?, ?> m && m.get("keyValues") instanceof List<?> keys) {
                    for (var entry : keys)
                        if (entry instanceof Map<?, ?> key
                                && "queueId".equals(key.get("key"))
                                && key.get("value") instanceof Map<?, ?> val)
                            return encoded(val.get("value"));
                }
            }
        return "";
    }
}

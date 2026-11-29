package de.neitzel.stalwartadminfx;

import org.xbill.DNS.*;
import org.xbill.DNS.Record;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** Compares the public Stalwart zone proposal with records returned by one desktop DNS resolver. */
final class DomainZoneAudit {
    /** DNS comparison independent of signing-key lifecycle and certificate evidence. */
    enum State {
        /** All required data was published. */
        MATCH,
        /** Published data differs from the requested RRset. */
        DIFFERENT,
        /** The resolver confirmed an absent name or RRset. */
        MISSING,
        /** Resolver or protocol error prevented a comparison. */
        UNAVAILABLE
    }

    /**
     * Actual evidence for one name and type.
     *
     * @param state comparison or availability result
     * @param actual published RDATA or DNS response status
     */
    record Result(State state, List<String> actual) {}

    /**
     * Records belonging to one DNS owner and type.
     *
     * @param owner fully qualified DNS owner
     * @param type numeric DNS record type
     * @param expected distinct RDATA supplied by Stalwart
     */
    record Records(Name owner, int type, List<String> expected) {
        /**
         * Compares wire-equivalent values, concatenating segmented TXT character strings.
         *
         * @param observed complete matching RRset from the resolver
         * @return classified comparison and original presentation of the published records
         * @throws IOException for invalid DNS presentation data
         */
        Result compare(List<String> observed) throws IOException {
            if (observed.isEmpty()) return new Result(State.MISSING, List.of());
            var wanted = canonical(expected);
            var actual = canonical(observed);
            boolean exact =
                    type != Type.TXT
                            || owner.toString().toLowerCase(Locale.ROOT).contains("._domainkey.");
            return new Result(
                    (exact ? actual.equals(wanted) : matchesTxt(wanted, actual))
                            ? State.MATCH
                            : State.DIFFERENT,
                    List.copyOf(observed));
        }

        /**
         * Compares expected TXT data while allowing unrelated domain ownership records.
         *
         * @param wanted canonical public text records in Stalwart's zone
         * @param actual canonical public text records in the resolver response
         * @return true when all records exist and no extra sender or DMARC policy conflicts
         */
        private static boolean matchesTxt(Set<String> wanted, Set<String> actual) {
            if (!actual.containsAll(wanted)) return false;
            for (var prefix :
                    List.of("(?i)v=spf1(?: .*|$)", "(?i)v\\s*=\\s*DMARC1(?:\\s*;.*|\\s*$)")) {
                if (wanted.stream().anyMatch(v -> v.matches(prefix))
                        && actual.stream().anyMatch(v -> v.matches(prefix) && !wanted.contains(v)))
                    return false;
            }
            return true;
        }

        /**
         * Converts RDATA presentation forms to comparable DNS bytes.
         *
         * @param values records with the selected owner and type
         * @return distinct canonical record values
         * @throws IOException when an RDATA value cannot be parsed
         */
        private Set<String> canonical(List<String> values) throws IOException {
            var result = new HashSet<String>();
            for (String value : values) {
                var r = Record.fromString(owner, type, DClass.IN, 0, value, Name.root);
                var bytes = r.rdataToWireCanonical();
                if (r instanceof TXTRecord txt) {
                    var joined = new ByteArrayOutputStream();
                    for (Object chunk : txt.getStringsAsByteArrays())
                        joined.writeBytes((byte[]) chunk);
                    bytes = joined.toByteArray();
                }
                result.add(
                        type == Type.TXT
                                ? new String(bytes, StandardCharsets.ISO_8859_1)
                                : Base64.getEncoder().encodeToString(bytes));
            }
            return result;
        }

        /**
         * Queries exactly this DNS owner, class and record type at the configured resolver.
         *
         * @param endpoint desktop resolver with explicit port
         * @return comparison with published records or status explaining the absence of evidence
         * @throws IOException when the selected resolver could not be reached or answered
         *     incorrectly
         */
        Result lookup(InetSocketAddress endpoint) throws IOException {
            var resolver = new SimpleResolver(endpoint);
            resolver.setTimeout(Duration.ofSeconds(3));
            var response =
                    resolver.send(Message.newQuery(Record.newRecord(owner, type, DClass.IN)));
            return answer(response);
        }

        /**
         * Compares direct publication at the requested owner, including unexpected CNAME aliases.
         *
         * @param response complete DNS response to the selected question
         * @return strict comparison retaining an observed alias even if its target TXT was returned
         * @throws IOException when published RDATA could not be decoded
         */
        Result answer(Message response) throws IOException {
            int code = response.getRcode();
            if (code != Rcode.NOERROR && code != Rcode.NXDOMAIN)
                return new Result(State.UNAVAILABLE, List.of(Rcode.string(code)));
            if (type != Type.CNAME) {
                var alias =
                        response.getSection(Section.ANSWER).stream()
                                .filter(
                                        r ->
                                                r.getDClass() == DClass.IN
                                                        && r.getName().equals(owner)
                                                        && r instanceof CNAMERecord)
                                .map(r -> "CNAME " + r.rdataToString())
                                .toList();
                if (!alias.isEmpty()) return new Result(State.DIFFERENT, alias);
            }
            if (code == Rcode.NXDOMAIN)
                return new Result(State.MISSING, List.of(Rcode.string(code)));
            return compare(
                    response.getSection(Section.ANSWER).stream()
                            .filter(
                                    r ->
                                            r.getName().equals(owner)
                                                    && r.getType() == type
                                                    && r.getDClass() == DClass.IN)
                            .map(Record::rdataToString)
                            .toList());
        }
    }

    /**
     * Parses an in-memory server proposal including multiline and split DKIM TXT values.
     *
     * @param domain verified primary DNS name used as the zone origin
     * @param zone Stalwart-generated zone-file text
     * @return distinct RRsets in publication order
     * @throws IOException if the server returned invalid zone data
     */
    static List<Records> parse(String domain, String zone) throws IOException {
        var origin = Name.fromString(domain, Name.root);
        /**
         * Groups proposed DNS records that belong to the same RRset.
         * @param owner fully qualified owner name
         * @param type DNS resource record type
         */
        record Key(Name owner, int type) {}
        var groups = new LinkedHashMap<Key, Set<String>>();
        try (var reader =
                new Master(
                        new ByteArrayInputStream(zone.getBytes(StandardCharsets.UTF_8)),
                        origin,
                        0)) {
            reader.disableIncludes();
            reader.expandGenerate(false);
            Record record;
            while ((record = reader.nextRecord()) != null) {
                if (record.getDClass() == DClass.IN)
                    groups.computeIfAbsent(
                                    new Key(record.getName(), record.getType()),
                                    unused -> new LinkedHashSet<>())
                            .add(record.rdataToString());
            }
        }
        return groups.entrySet().stream()
                .map(
                        e ->
                                new Records(
                                        e.getKey().owner(),
                                        e.getKey().type(),
                                        List.copyOf(e.getValue())))
                .toList();
    }

    /** Provides stateless inspection of domain setup evidence. */
    private DomainZoneAudit() {}
}

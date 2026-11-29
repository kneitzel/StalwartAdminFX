package de.neitzel.stalwartadminfx.checks.protocol;

import static de.neitzel.stalwartadminfx.checks.CheckPlan.Finding.*;

import de.neitzel.stalwartadminfx.checks.CheckPlan.Observation;

import org.xbill.DNS.*;
import org.xbill.DNS.Record;

import java.net.*;
import java.time.*;
import java.util.*;

/**
 * Reads typed public DNS evidence at one explicitly selected resolver, preserving its query source.
 */
final class DnsCheck {

    /** Groups DNS measurement operations behind static entry points. */
    private DnsCheck() {}

    /**
     * Reads records for the configured owner, returning DNS status and selected resource data.
     *
     * @param target resolver address, owner name, port and method
     * @param deadline shared run deadline
     * @return source and selected DNS data or an explicit lookup result
     * @throws Exception when the resolver cannot be reached or the request cannot be decoded
     */
    static Observation inspect(ProtocolTarget target, Instant deadline) throws Exception {
        var configured =
                target.address() == null
                        ? ResolverConfig.getCurrentConfig().server().getAddress()
                        : InetAddress.ofLiteral(target.address());
        var resolver = new SimpleResolver(new InetSocketAddress(configured, target.port()));
        resolver.setTimeout(Duration.ofMillis(ProtocolChecks.remaining(deadline)));
        int type =
                switch (target.method()) {
                    case DNS_MX -> Type.MX;
                    case DNS_A -> Type.A;
                    case DNS_AAAA -> Type.AAAA;
                    default -> Type.TXT;
                };
        var name = Name.fromString(target.host(), Name.root);
        String source =
                configured.getHostAddress()
                        + ":"
                        + target.port()
                        + " · "
                        + name
                        + " "
                        + Type.string(type)
                        + " · ";
        var question = Message.newQuery(Record.newRecord(name, type, DClass.IN));
        var answer =
                ProtocolChecks.await(resolver.sendAsync(question).toCompletableFuture(), deadline);
        if (answer.getRcode() != Rcode.NOERROR)
            return new Observation(
                    answer.getRcode() == Rcode.NXDOMAIN ? FAILED : NO_MEASUREMENT,
                    source + Rcode.string(answer.getRcode()));
        var records = answer.getSection(Section.ANSWER);
        var owner = name;
        for (int i = 0; i < 16; i++) {
            var current = owner;
            var cname =
                    records.stream()
                            .filter(r -> r instanceof CNAMERecord && r.getName().equals(current))
                            .findFirst();
            if (cname.isEmpty()) break;
            owner = ((CNAMERecord) cname.get()).getTarget();
        }
        var data = new ArrayList<String>();
        for (var record : records) {
            if (record.getType() != type
                    || !record.getName().equals(owner)
                    || record.getDClass() != DClass.IN) continue;
            String value;
            if (record instanceof TXTRecord txt)
                value = policy(target.method(), String.join("", txt.getStrings()));
            else value = record.rdataToString();
            if (value != null) data.add(value);
        }
        boolean multiplePolicies = data.size() > 1 && (target.method() == ProtocolTarget.Method.DNS_SPF
                || target.method() == ProtocolTarget.Method.DNS_DMARC);
        if (multiplePolicies) return new Observation(FAILED, source + "Multiple policy records (" + data.size() + ")");
        return new Observation(
                data.isEmpty() ? FAILED : SUCCESS,
                source + (data.isEmpty() ? "NODATA" : String.join(" | ", data)));
    }

    /**
     * Projects matching public policies. Suppresses unrelated TXT material and raw DKIM keys.
     *
     * @param method SPF, DKIM or DMARC projection
     * @param text concatenated TXT record fragments
     * @return projected public data or null when the record does not match
     * @throws Exception if the DKIM fingerprint algorithm is unavailable
     */
    private static String policy(ProtocolTarget.Method method, String text) throws Exception {
        if (method == ProtocolTarget.Method.DNS_SPF)
            return text.matches("(?i)v=spf1(?: [\\x20-\\x7e]*)?") ? text : null;
        var tags = new LinkedHashMap<String, String>();
        for (String item : text.split(";")) {
            String[] pair = item.strip().split("=", 2);
            if (pair.length == 2)
                tags.put(pair[0].strip().toLowerCase(Locale.ROOT), pair[1].strip());
        }
        if (method == ProtocolTarget.Method.DNS_DMARC)
            return "DMARC1".equals(tags.get("v"))
                            && Set.of("none", "quarantine", "reject")
                                    .contains(tags.getOrDefault("p", ""))
                    ? "v=DMARC1; p=" + tags.get("p")
                    : null;
        if (!tags.getOrDefault("v", "DKIM1").equals("DKIM1")
                || !tags.containsKey("p")
                || tags.get("p").isEmpty()) return null;
        try {
            var key = Base64.getDecoder().decode(tags.get("p").replace(" ", ""));
            var digest = java.security.MessageDigest.getInstance("SHA-256").digest(key);
            return "DKIM SHA-256 " + HexFormat.of().formatHex(digest);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}

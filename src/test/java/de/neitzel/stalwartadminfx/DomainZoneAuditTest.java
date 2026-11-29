package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

/** Exercises DNS zone comparisons and ownership checks for generated signing keys. */
class DomainZoneAuditTest {
    /** Creates the fixture for one zone audit test. */
    DomainZoneAuditTest() {}

    /**
     * Compares MX and split DKIM TXT answers across repeated audits against the same expected zone.
     *
     * @throws Exception if the zone fixture or DNS comparison cannot be evaluated
     */
    @Test
    void comparesRealMxAndSplitDkimTxtAndRerunsWithoutChangingTheExpectedRecords()
            throws Exception {
        var plan =
                DomainZoneAudit.parse(
                        "example.test",
                        """
                        example.test. IN MX 10 mx.example.test.
                        sel._domainkey.example.test. IN TXT "v=DKIM1; k=rsa; " "p=ABCD"
                        """);
        var mx = plan.getFirst();
        var dkim = plan.getLast();
        assertEquals(
                DomainZoneAudit.State.DIFFERENT, mx.compare(List.of("20 wrong.test.")).state());
        assertEquals(
                DomainZoneAudit.State.MATCH, mx.compare(List.of("10 MX.EXAMPLE.TEST.")).state());
        assertEquals(
                DomainZoneAudit.State.DIFFERENT,
                dkim.compare(List.of("\"v=DKIM1; k=rsa; p=AAAA\"")).state());
        assertEquals(
                DomainZoneAudit.State.MATCH,
                dkim.compare(List.of("\"v=DKIM1; k=rsa; p=ABCD\"")).state());
        assertEquals(DomainZoneAudit.State.MISSING, dkim.compare(List.of()).state());
    }

    /**
     * Parses multiline RSA data and keeps the full set of MX answers visible on mismatch.
     *
     * @throws Exception if the zone fixture or DNS comparison cannot be evaluated
     */
    @Test
    void parsesMultilineRsaAndRetainsAllMxRecordsWhenOneDisagrees() throws Exception {
        var records =
                DomainZoneAudit.parse(
                        "example.test",
                        """
                        example.test. IN MX 10 a.example.test.
                        example.test. IN MX 20 b.example.test.
                        rsa._domainkey.example.test. IN TXT (
                            "v=DKIM1; k=rsa; "
                            "p=ABCD"
                        )
                        """);
        assertEquals(2, records.size());
        assertEquals(
                DomainZoneAudit.State.DIFFERENT,
                records.getFirst().compare(List.of("10 a.example.test.")).state());
        assertEquals(
                DomainZoneAudit.State.MATCH,
                records.getLast().compare(List.of("\"v=DKIM1; k=rsa; p=ABCD\"")).state());
    }

    /**
     * Distinguishes unrelated TXT records from conflicting mail policy records.
     *
     * @throws Exception if the zone fixture or DNS comparison cannot be evaluated
     */
    @Test
    void unrelatedTxtCanCoexistButConflictingPoliciesAreNotAMatch() throws Exception {
        for (var record :
                List.of(
                        "example.test. IN TXT \"v=spf1 mx -all\"",
                        "_dmarc.example.test. IN TXT \"v=DMARC1; p=reject\"")) {
            var row = DomainZoneAudit.parse("example.test", record).getFirst();
            String wanted = row.expected().getFirst();
            assertEquals(
                    DomainZoneAudit.State.MATCH,
                    row.compare(List.of(wanted, "\"unrelated-validation=abcd\"")).state());
            String extra = record.contains("spf1") ? "\"v=SPF1 +all\"" : "\"v=DMARC1; p=none\"";
            assertEquals(
                    DomainZoneAudit.State.DIFFERENT,
                    row.compare(List.of(wanted, "\"unrelated-validation=abcd\"", extra)).state());
        }
    }

    /**
     * Reports an unexpected signing selector CNAME separately from a missing TXT record.
     *
     * @throws Exception if the zone fixture or DNS comparison cannot be evaluated
     */
    @Test
    void distinguishesAnUnexpectedDkimCnameFromAnAbsentTxt() throws Exception {
        var record =
                DomainZoneAudit.parse(
                                "example.test",
                                "sel._domainkey.example.test. IN TXT \"v=DKIM1; p=abc\"")
                        .getFirst();
        var alias = org.xbill.DNS.Name.fromString("elsewhere.test.");
        var answer = new org.xbill.DNS.Message();
        answer.addRecord(
                new org.xbill.DNS.CNAMERecord(record.owner(), org.xbill.DNS.DClass.IN, 60, alias),
                org.xbill.DNS.Section.ANSWER);
        assertEquals(
                new DomainZoneAudit.Result(
                        DomainZoneAudit.State.DIFFERENT, List.of("CNAME elsewhere.test.")),
                record.answer(answer));
        answer.addRecord(
                new org.xbill.DNS.TXTRecord(alias, org.xbill.DNS.DClass.IN, 60, "v=DKIM1; p=abc"),
                org.xbill.DNS.Section.ANSWER);
        assertEquals(
                new DomainZoneAudit.Result(
                        DomainZoneAudit.State.DIFFERENT, List.of("CNAME elsewhere.test.")),
                record.answer(answer));
        answer.removeAllRecords(org.xbill.DNS.Section.ANSWER);
        answer.addRecord(
                new org.xbill.DNS.CNAMERecord(record.owner(), org.xbill.DNS.DClass.IN, 60, alias),
                org.xbill.DNS.Section.ANSWER);
        answer.getHeader().setRcode(org.xbill.DNS.Rcode.NXDOMAIN);
        assertEquals(
                new DomainZoneAudit.Result(
                        DomainZoneAudit.State.DIFFERENT, List.of("CNAME elsewhere.test.")),
                record.answer(answer));
    }

    /** Rejects signing-key cleanup when a new key appears or a recorded identity changes. */
    @Test
    void newOrChangedKeyBlocksCleanupOfAllRecordedKeys() {
        var a = new ControlledDomainSetupIT.KeyIdentity("a", "d", "Dkim1Ed25519Sha256", "ed");
        var b = new ControlledDomainSetupIT.KeyIdentity("b", "d", "Dkim1RsaSha256", "rsa");
        var owned = java.util.Map.of("a", a, "b", b);
        var renamed = new ControlledDomainSetupIT.KeyIdentity("a", "d", a.type(), "changed");
        var changed = java.util.Map.of("a", renamed, "b", b);
        assertThrows(
                AssertionError.class,
                () -> ControlledDomainSetupIT.removable(owned, changed, changed));
        var extra = new ControlledDomainSetupIT.KeyIdentity("foreign", "d", b.type(), "other");
        assertThrows(
                AssertionError.class,
                () ->
                        ControlledDomainSetupIT.removable(
                                owned, java.util.Map.of("foreign", extra, "a", a, "b", b), owned));
        assertEquals(
                List.of("a"),
                ControlledDomainSetupIT.removable(
                        owned, java.util.Map.of("a", a), java.util.Map.of("a", a)));
    }
}

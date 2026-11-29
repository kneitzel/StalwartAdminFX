package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class DomainZoneAuditTest {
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
}

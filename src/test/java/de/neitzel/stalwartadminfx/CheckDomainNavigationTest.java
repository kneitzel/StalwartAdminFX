package de.neitzel.stalwartadminfx;

import static org.junit.jupiter.api.Assertions.*;

import de.neitzel.stalwartadminfx.checks.protocol.ProtocolTarget;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Exercises authenticated and DNS identity boundaries at the domain-to-check navigation seam. */
class CheckDomainNavigationTest {
    /** Creates the fixture for one check-to-domain navigation test. */
    CheckDomainNavigationTest() {}

    /** Checks that a verified mail recipient links only to the matching domain on its own server. */
    @Test
    void verifiedRecipientsResolveToTheirOwnServerAndExactDomain() {
        var owner = UUID.randomUUID();
        var target = new ProtocolTarget(UUID.randomUUID(), "Delivery", "mx", ProtocolTarget.Method.MX_DELIVERY,
                "server.test", 443, null, owner, "checked@Example.Test", 10, 14);
        var profile = new CheckSession.Profile(target.id(), target.name(), target.alias(), null, target, null);
        assertTrue(CheckSession.relatesTo(profile, owner, "example.test."));
        assertFalse(CheckSession.relatesTo(profile, UUID.randomUUID(), "example.test."));
        assertFalse(CheckSession.relatesTo(profile, owner, "server.test"));
        assertFalse(CheckSession.relatesTo(profile, owner, "other.test"));
    }

    /** Checks exact selector ownership and normalized internationalized domains when resolving a check target. */
    @Test
    void selectorOwnerAndInternationalizedDomainMatchExactly() {
        var target = new ProtocolTarget(UUID.randomUUID(), "Key", "dkim", ProtocolTarget.Method.DNS_DKIM,
                "s._domainkey.xn--bcher-kva.test", 53, null, null, null, 10, 14);
        var profile = new CheckSession.Profile(target.id(), target.name(), target.alias(), null, target, null);
        assertTrue(CheckSession.relatesTo(profile, UUID.randomUUID(), "Bücher.test."));
        assertFalse(CheckSession.relatesTo(profile, UUID.randomUUID(), "test"));
        assertFalse(CheckSession.relatesTo(profile, UUID.randomUUID(), ""));
    }
}

"""Exercise DKIM ownership boundaries for the opt-in write acceptance fixture."""
import unittest
from m2_dkim import capture, removable


def key(identity, kind, domain="d"):
    return {"id": identity, "domainId": domain, "@type": kind, "selector": "s-" + identity}


class OwnershipTest(unittest.TestCase):
    ed = key("1", "Dkim1Ed25519Sha256")
    rsa = key("2", "Dkim1RsaSha256")

    def test_waits_for_both_algorithms_and_retains_each_identity(self):
        responses = iter([[self.ed], [self.rsa, self.ed]])
        observed = capture("d", lambda: next(responses), wait=lambda: None)
        self.assertEqual({"1": self.ed, "2": self.rsa}, observed)
        self.assertEqual(["2"], removable("d", observed, [self.rsa], [self.rsa]))

    def test_new_or_reassigned_key_blocks_cleanup(self):
        owned = {"1": self.ed, "2": self.rsa}
        cases = [
            ([self.ed, self.rsa, key("foreign", "Dkim1RsaSha256")], [self.ed, self.rsa]),
            ([self.ed], [self.ed, {**self.rsa, "domainId": "other"}]),
            ([self.rsa], [{**self.rsa, "selector": "reassigned"}]),
            ([self.ed], []),
        ]
        for scanned, readback in cases:
            with self.subTest(scanned=scanned):
                with self.assertRaises(RuntimeError):
                    removable("d", owned, scanned, readback)

    def test_extra_or_duplicate_algorithms_block_capture(self):
        for scanned in ([self.ed, self.rsa, key("3", "Dkim1RsaSha256")],
                        [self.ed, key("3", "Dkim1Ed25519Sha256")]):
            with self.assertRaises(RuntimeError):
                capture("d", lambda: scanned, wait=lambda: None)

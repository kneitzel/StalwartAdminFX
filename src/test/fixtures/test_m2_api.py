"""Verify the repository-owned HTTP adapter without an administrative login."""
import base64
import json
import unittest
from io import BytesIO
from unittest.mock import Mock
from urllib.error import HTTPError
from urllib.request import Request

from m2_api import FixtureApi, NoRedirect


class FixtureApiTest(unittest.TestCase):
    def setUp(self):
        self.api = FixtureApi({"base_url": "https://127.0.0.1:9443",
                               "admin": "seed", "admin_password": "test-value"}, None)
        self.transport = self.api.http = Mock()

    def response(self, payload):
        self.transport.open.return_value = BytesIO(json.dumps(payload).encode())

    def test_standard_envelope_authorization_and_matching_reply(self):
        self.response({"methodResponses": [["x:Domain/get", {"accountId": "admin", "list": []}, "m2"]]})
        self.assertEqual([], self.api.call("x:Domain/get", {"accountId": "admin"})["list"])
        request = self.transport.open.call_args.args[0]
        self.assertEqual("https://127.0.0.1:9443/jmap/", request.full_url)
        self.assertEqual("Basic " + base64.b64encode(b"seed:test-value").decode(),
                         request.get_header("Authorization"))
        self.assertEqual(["urn:ietf:params:jmap:core", "urn:stalwart:jmap"], json.loads(request.data)["using"])
        self.response({"methodResponses": [["x:Domain/get", {"accountId": "user"}, "m2"]]})
        self.api.call("x:Domain/get", {"accountId": "user"}, bearer="separate-test-value")
        self.assertEqual("Bearer separate-test-value", self.transport.open.call_args.args[0].get_header("Authorization"))

    def test_errors_are_sanitized_and_mismatched_replies_rejected(self):
        for response in (["error", {"description": "LEAK-SENTINEL"}, "m2"],
                         ["x:Domain/set", {"accountId": "a", "notDestroyed": {"x": {"description": "LEAK-SENTINEL"}}}, "m2"],
                         ["x:Domain/set", {"accountId": "other"}, "m2"],
                         ["x:Domain/set", {"accountId": "a"}, "other"]):
            self.response({"methodResponses": [response]})
            with self.assertRaises(RuntimeError) as failed:
                self.api.call("x:Domain/set", {"accountId": "a"})
            self.assertNotIn("LEAK-SENTINEL", str(failed.exception))

    def test_only_discovery_may_follow_the_documented_same_origin_session_redirect(self):
        path = self.api.origin + "/.well-known/jmap"
        def redirect(location):
            return HTTPError(path, 307, "Temporary Redirect", {"Location": location}, BytesIO())
        self.transport.open.side_effect = [redirect("/jmap/session"), BytesIO(b'{"capabilities":{}}')]
        self.assertIn("capabilities", self.api.request("/.well-known/jmap"))
        self.assertEqual(self.api.origin + "/jmap/session", self.transport.open.call_args.args[0].full_url)
        for start, location in [("/.well-known/jmap", "https://other.invalid/jmap/session"),
                                ("/jmap/", "/jmap/session")]:
            self.transport.open.reset_mock()
            self.transport.open.side_effect = [redirect(location)]
            with self.assertRaisesRegex(RuntimeError, "307"):
                self.api.request(start)
            self.assertEqual(1, self.transport.open.call_count)

    def test_no_credentials_follow_redirects_or_absolute_urls(self):
        with self.assertRaises(ValueError):
            self.api.request("https://unrelated.example.invalid/")
        self.transport.open.assert_not_called()
        request = Request("https://127.0.0.1/", headers={"Authorization": "Bearer TEST"})
        self.assertIsNone(NoRedirect().redirect_request(request, None, 302, "", {}, "https://elsewhere.invalid"))

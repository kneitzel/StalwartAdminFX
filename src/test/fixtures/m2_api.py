"""Authenticated HTTP reads and JMAP calls for the explicit M2 loopback fixture."""
import base64
import json
from urllib.error import HTTPError
from urllib.parse import urljoin, urlsplit
from urllib.request import build_opener, HTTPRedirectHandler, HTTPSHandler, ProxyHandler, Request


class NoRedirect(HTTPRedirectHandler):
    """Keep credentials on the configured loopback endpoint."""

    def redirect_request(self, request, fp, code, msg, headers, newurl):
        return None


class FixtureApi:
    """Bind the private fixture's Basic or Bearer credentials to its verified HTTPS origin."""

    def __init__(self, profile, context):
        self.profile = profile
        origin = urlsplit(profile["base_url"])
        if (origin.scheme != "https" or origin.hostname != "127.0.0.1"
                or origin.username is not None or origin.password is not None
                or origin.path not in ("", "/") or origin.query or origin.fragment):
            raise ValueError("Expected a numeric HTTPS loopback origin")
        self.origin = "https://" + origin.netloc
        self.http = build_opener(ProxyHandler({}), HTTPSHandler(context=context), NoRedirect())

    def request(self, path, who="admin", body=None, *, bearer=None):
        """Read one fixture session, permission document or JMAP envelope with a finite timeout."""
        if path not in ("/.well-known/jmap", "/api/account", "/jmap/"):
            raise ValueError("Unknown M2 endpoint")
        if bearer is None:
            pair = self.profile[who] + ":" + self.profile[who + "_password"]
            authorization = "Basic " + base64.b64encode(pair.encode()).decode("ascii")
        else:
            authorization = "Bearer " + bearer
        req = Request(self.origin + path, data=json.dumps(body).encode() if body is not None else None,
                      headers={"Authorization": authorization, "Content-Type": "application/json"})
        try:
            response = self.http.open(req, timeout=12)
        except HTTPError as error:
            # Stalwart 1.2.1 discovers the Session via a redirect from the well-known resource.
            session = self.origin + "/jmap/session"
            if (path != "/.well-known/jmap" or body is not None
                    or error.code not in (301, 302, 303, 307, 308)
                    or urljoin(req.full_url, error.headers.get("Location", "")) != session):
                error.close()
                raise RuntimeError(f"M2 fixture HTTP request failed ({error.code})") from None
            error.close()
            response = self.http.open(Request(session, headers=req.headers), timeout=12)
        with response:
            return json.load(response)

    def call(self, method, arguments, who="admin", *, bearer=None):
        """Require an attributed response for the selected account and success for all changed IDs."""
        response = self.request("/jmap/", who, {
            "using": ["urn:ietf:params:jmap:core", "urn:stalwart:jmap"],
            "methodCalls": [[method, arguments, "m2"]],
        }, bearer=bearer)
        replies = response.get("methodResponses")
        if not isinstance(replies, list) or len(replies) != 1 or not isinstance(replies[0], list) or len(replies[0]) != 3:
            raise RuntimeError("Unexpected M2 JMAP envelope")
        name, data, call_id = replies[0]
        if (name != method or call_id != "m2" or not isinstance(data, dict)
                or data.get("accountId") != arguments["accountId"]):
            raise RuntimeError("M2 JMAP call failed or could not be attributed")
        if any(data.get(k) for k in ("notCreated", "notUpdated", "notDestroyed")):
            raise RuntimeError("Stalwart refused the M2 object change")
        return data

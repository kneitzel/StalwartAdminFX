"""Prepare and reconcile owned Stalwart 1.2.1 M2 data on the private loopback fixture."""
import argparse
import json
import os
import secrets
import smtplib
import ssl
import sys
from m2_dkim import capture, removable
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

if not __debug__:
    sys.exit("This acceptance script requires enabled assertions")

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("fixture", type=Path)
parser.add_argument("command", choices=("prepare", "check", "cleanup"))
args = parser.parse_args()
fixture = args.fixture.resolve()
profile = json.loads((fixture / "profile.json").read_text())
endpoint = urlsplit(profile["base_url"])
if endpoint.scheme != "https" or endpoint.hostname != "127.0.0.1" or profile["domain"] != "fx.test":
    sys.exit("Expected the isolated HTTPS loopback fx.test fixture")
sys.path.insert(0, str(fixture))
from api import call, request, p as private_credentials  # authenticated private fixture client

statefile = fixture / "m2-write.json"
state = json.loads(statefile.read_text()) if statefile.exists() else {}
def scoped_request(path, body=None):
    req = Request(profile["base_url"] + path, data=json.dumps(body).encode() if body else None,
                  headers={"Authorization": "Bearer " + state["key"], "Content-Type": "application/json"})
    with urlopen(req, context=ssl.create_default_context(cafile=profile["ca_file"]), timeout=12) as response:
        return json.load(response)


if args.command == "check":
    account = scoped_request("/.well-known/jmap")["primaryAccounts"]["urn:stalwart:jmap"]
else:
    account = request("/.well-known/jmap")["primaryAccounts"]["urn:stalwart:jmap"]


def save():
    temporary = statefile.with_suffix(".tmp")
    with os.fdopen(os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as out:
        json.dump(state, out)
    temporary.replace(statefile)


def observe(method, arguments):
    if args.command == "check":
        envelope = scoped_request("/jmap/", {"using": ["urn:ietf:params:jmap:core", "urn:stalwart:jmap"],
                                             "methodCalls": [[method, arguments, "read"]]})
        name, data, _ = envelope["methodResponses"][0]
        if name != method or data.get("accountId") != account:
            raise RuntimeError("Limited reader could not verify fixture objects")
    else:
        data = call(method, arguments)
    return data


def get(kind, ids, fields):
    return observe(f"x:{kind}/get", {"accountId": account, "ids": ids, "properties": fields})["list"]


def current_default():
    return get("SystemSettings", ["singleton"], ["defaultDomainId"])[0]["defaultDomainId"]


def create(slot, kind, payload, who="admin", wire_account=None):
    if slot not in state:
        result = call(f"x:{kind}/set", {"accountId": wire_account or account, "create": {"new": payload}}, who)["created"]["new"]
        state[slot] = result["id"]
        if slot == "keyId":
            state["key"] = result["secret"]
        save()


def signatures(owned_domain):
    ids = observe("x:DkimSignature/query", {"accountId": account, "filter": {"domainId": owned_domain}})["ids"]
    rows = signature_details(ids)
    if len(ids) != len(set(ids)) or set(ids) != {row["id"] for row in rows}:
        raise RuntimeError("Incomplete DKIM read")
    return rows


def signature_details(ids):
    return get("DkimSignature", list(ids), ["id", "domainId", "selector", "@type"]) if ids else []


def confirmed_keys(slot):
    domain = state[slot]
    owned = state.get("ownedDkim", {}).get(slot, {})
    return removable(domain, owned, signatures(domain), signature_details(owned))


def remove(kind, slot):
    if slot in state and get(kind, [state[slot]], ["id"]):
        call(f"x:{kind}/set", {"accountId": account, "destroy": [state[slot]]})


def check_recipients():
    context = ssl.create_default_context(cafile=profile["ca_file"])
    with smtplib.SMTP_SSL("127.0.0.1", profile["smtp_port"], context=context, timeout=10) as smtp:
        smtp.login(profile["sender"], profile["sender_password"])
        for address in [state["aliasOwnerName"] + "@fx.test", state["memberName"] + "@fx.test"]:
            assert smtp.mail(profile["sender"])[0] == 250
            code = smtp.rcpt(address)[0]
            if code != 250:
                raise RuntimeError(f"Retained primary recipient not accepted: SMTP {code}")
            smtp.rset()


if args.command == "prepare":
    if not state:
        prefix = "m2-" + secrets.token_hex(4)
        original = current_default()
        assert get("Domain", [original], ["name"])[0]["name"] == "fx.test"
        state.update(original=original, prefix=prefix, protectedName=prefix + "-protected.fx.test",
                     targetName=prefix + "-remove.fx.test", aliasOwnerName=prefix + "-owner",
                     memberName=prefix + "-member")
        save()
    assert current_default() == state["original"]
    if "seeded" in state:
        sys.exit("A prepared M2 fixture already exists; check or clean it before seeding again")
    owned = state.setdefault("ownedDkim", {})
    for slot in ("protected", "target"):
        if slot in state and slot not in owned:
            sys.exit("Incomplete DKIM ownership evidence from an interrupted prepare; inspect the fixture")
        if slot not in state:
            create(slot, "Domain", {"name": state[slot + "Name"]})
            owned[slot] = capture(state[slot], lambda: signatures(state[slot]))
            save()
        confirmed_keys(slot)
    create("group", "Account", {"@type": "Group", "name": "local-group", "domainId": state["target"],
             "permissions": {"@type": "Replace", "enabledPermissions": {"authenticate": True}}})
    for slot in ("aliasOwner", "member"):
        user = {"@type": "User", "name": state[slot + "Name"], "domainId": state["original"],
                "roles": {"@type": "User"}, "permissions": {"@type": "Replace", "enabledPermissions": {"authenticate": True}},
                "credentials": {"0": {"@type": "Password", "secret": secrets.token_urlsafe(30)}}}
        if slot == "aliasOwner":
            user["aliases"] = {"0": {"enable": True, "name": "external", "domainId": state["target"]}}
        else:
            user["memberGroupIds"] = {state["group"]: True}
        create(slot, "Account", user)
    rights = {"authenticate", "sysSystemSettingsGet", "sysSystemSettingsUpdate", "sysDomainGet",
              "sysDomainQuery", "sysDomainDestroy", "sysAccountGet", "sysAccountQuery", "sysAccountUpdate",
              "sysAccountDestroy", "sysDkimSignatureGet", "sysDkimSignatureQuery", "sysDkimSignatureDestroy",
              "sysMailingListGet", "sysMailingListQuery", "sysTaskGet", "sysTaskQuery"}
    assert rights <= set(request("/api/account")["permissions"])
    expiry = (datetime.now(timezone.utc) + timedelta(hours=4)).strftime("%Y-%m-%dT%H:%M:%SZ")
    if "issuerPassword" not in state:
        state["issuerPassword"] = secrets.token_urlsafe(40)
        save()
    issuer_name = state["prefix"] + "-issuer"
    create("issuer", "Account", {"@type": "User", "name": issuer_name, "domainId": state["original"],
           "roles": {"@type": "User"}, "credentials": {"0": {"@type": "Password", "secret": state["issuerPassword"]}},
           "permissions": {"@type": "Replace", "enabledPermissions": dict.fromkeys(rights | {"sysApiKeyCreate", "sysApiKeyDestroy", "sysApiKeyGet"}, True)}})
    private_credentials["m2issuer"] = issuer_name + "@fx.test"
    private_credentials["m2issuer_password"] = state["issuerPassword"]
    issuer_account = request("/.well-known/jmap", "m2issuer")["primaryAccounts"]["urn:stalwart:jmap"]
    create("keyId", "ApiKey", {"description": "M2 fixture " + state["prefix"], "expiresAt": expiry,
                               "permissions": {"@type": "Replace", "permissions": dict.fromkeys(rights, True)}}, "m2issuer", issuer_account)
    check_recipients()
    state["seeded"] = True
    save()
    print("Prepared two owned domains, a local group, two foreign users, an external alias, a membership,",
          sum(map(len, owned.values())), "DKIM signatures and a limited test identity.")
elif args.command == "check":
    assert state.get("seeded") and current_default() == state["original"]
    assert not get("Domain", [state["target"]], ["id"])
    assert not get("Account", [state["group"]], ["id"])
    assert not confirmed_keys("target")
    assert len(confirmed_keys("protected")) == 2
    assert not signatures(state["target"])
    assert get("Domain", [state["protected"]], ["id"])
    users = get("Account", [state["aliasOwner"], state["member"]], ["id", "domainId", "aliases", "memberGroupIds"])
    assert len(users) == 2 and all(user["domainId"] == state["original"] for user in users)
    for row in users:
        assert state["group"] not in row.get("memberGroupIds", {})
        assert all(alias["domainId"] != state["target"] for alias in row.get("aliases", {}).values())
    check_recipients()
    print("Restored default confirmed. Target domain, group and DKIM absent. Foreign owners retained; both primary addresses returned SMTP 250 before RSET.")
else:
    if not state:
        sys.exit("No owned M2 state to clean")
    prefix = state["prefix"]
    if not prefix.startswith("m2-") or state["protectedName"] != prefix + "-protected.fx.test" or state["targetName"] != prefix + "-remove.fx.test":
        sys.exit("M2 ownership manifest does not identify these fixture domains")
    for slot in ("protected", "target"):
        if slot in state:
            existing = get("Domain", [state[slot]], ["id", "name"])
            if any(record["name"] != state[slot + "Name"] for record in existing):
                sys.exit("Domain ownership changed before cleanup")
    for slot, local_name, domain_id in (("aliasOwner", state["aliasOwnerName"], state["original"]),
                                        ("member", state["memberName"], state["original"]),
                                        ("issuer", prefix + "-issuer", state["original"]),
                                        ("group", "local-group", state.get("target"))):
        if slot in state:
            records = get("Account", [state[slot]], ["id", "name", "domainId"])
            if any(record["name"] != local_name or record["domainId"] != domain_id for record in records):
                sys.exit("Account ownership changed before cleanup")
    for slot in ("target", "protected"):
        if slot in state:
            confirmed_keys(slot)
    original = state["original"]
    actual = current_default()
    if actual != original:
        if actual != state.get("protected"):
            sys.exit("Unrelated administrator changed the default; inspect before cleanup")
        call("x:SystemSettings/set", {"accountId": account, "update": {"singleton": {"defaultDomainId": original}}})
    assert current_default() == original
    for slot in ("aliasOwner", "member", "group"):
        remove("Account", slot)
    for slot in ("target", "protected"):
        if slot in state and get("Domain", [state[slot]], ["id"]):
            matches = confirmed_keys(slot)
            if matches:
                call("x:DkimSignature/set", {"accountId": account, "destroy": matches})
            if confirmed_keys(slot):
                sys.exit("DKIM remains on the owned domain; inspect before cleanup")
            remove("Domain", slot)
    remove("Account", "issuer")
    for kind, slots in (("Account", ["aliasOwner", "member", "group", "issuer"]), ("Domain", ["target", "protected"])):
        ids = [state[slot] for slot in slots if slot in state]
        assert not ids or not get(kind, ids, ["id"])
    assert current_default() == original
    statefile.unlink()
    print("All owned domains, accounts, DKIM signatures and the limited key cleaned. Original default confirmed.")

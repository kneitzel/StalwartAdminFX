"""Ownership checks for the isolated Stalwart 1.2.1 fixture's two automatic DKIM keys."""
import time

ALGORITHMS = {"Dkim1Ed25519Sha256", "Dkim1RsaSha256"}


def index(domain, rows):
    """Index public identity fields and fail closed on incomplete or ambiguous results."""
    result = {}
    for row in rows:
        if (not all(isinstance(row.get(field), str) and row[field]
                    for field in ("id", "domainId", "@type", "selector"))
                or row["domainId"] != domain or row["id"] in result):
            raise RuntimeError("DKIM identity or domain could not be confirmed")
        result[row["id"]] = row
    return result


def capture(domain, read, wait=lambda: time.sleep(1)):
    """Wait for the fixture's freshly provisioned Ed25519 and RSA pair, then freeze its IDs."""
    for attempt in range(60):
        current = index(domain, read())
        kinds = {row["@type"] for row in current.values()}
        if not kinds <= ALGORITHMS or len(kinds) != len(current):
            raise RuntimeError("Unexpected selectors during initial DKIM provisioning")
        if kinds == ALGORITHMS:
            return current
        if attempt < 59:
            wait()
    raise RuntimeError("Automatic DKIM pair incomplete; ownership could not be established")


def removable(domain, owned, scanned, readback):
    """Return only manifest IDs still bound to their exact observed domain, selector and type."""
    if not owned or index(domain, owned.values()) != owned:
        raise RuntimeError("Missing or inconsistent DKIM ownership manifest")
    current = index(domain, scanned)
    confirmed = index(domain, readback)
    if current != confirmed or any(owned.get(i) != row for i, row in current.items()):
        raise RuntimeError("Unrecorded or changed DKIM signature blocks fixture cleanup")
    return sorted(confirmed)

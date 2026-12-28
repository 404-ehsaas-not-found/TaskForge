"""End-to-end assertions against a running TaskForge stack."""
import argparse
import uuid
import urllib.error
from datetime import datetime, timedelta, timezone
from client import Client

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--base", default="http://127.0.0.1:8080")
p.add_argument("--wait", type=int, default=90, help="Health-check startup timeout in seconds")
args = p.parse_args()
c = Client(args.base)
c.ready(args.wait)
print("API healthy")

key = str(uuid.uuid4())
j = c.submit("Smoke word count", "WORD_COUNT", {"text":"one two three"}, key=key)
duplicate = c.submit("Smoke word count", "WORD_COUNT", {"text":"one two three"}, key=key)
assert duplicate["id"] == j["id"]
try:
    c.submit("Different request", "WORD_COUNT", {"text":"different"}, key=key)
    raise AssertionError("Expected an idempotency conflict")
except urllib.error.HTTPError as exc:
    assert exc.code == 409, exc.code
done = c.await_terminal(j["id"])
assert done["status"] == "SUCCEEDED" and done["result"]["words"] == 3 and done["attempts"] == 1
assert c.request("/api/jobs/" + j["id"] + "/logs")
print("PASS: successful execution, result, logs and API idempotency")

j = c.submit("Smoke transient retry", "FAIL_ONCE", {}, max_attempts=3)
done = c.await_terminal(j["id"])
assert done["status"] == "SUCCEEDED" and done["attempts"] == 2
print("PASS: automatic retry")

j = c.submit("Smoke terminal failure", "FAIL_ALWAYS", {}, max_attempts=2)
done = c.await_terminal(j["id"])
assert done["status"] == "FAILED" and done["attempts"] == 2
print("PASS: exhausted attempts")

j = c.submit("Smoke scheduled job", "CHECKSUM", {"text":"abc"},
             run_at=(datetime.now(timezone.utc)+timedelta(minutes=5)).isoformat())
assert c.job(j["id"])["status"] == "SCHEDULED"
assert c.request("/api/jobs/"+j["id"]+"/cancel", method="POST")["status"] == "CANCELLED"
c.request("/api/jobs/"+j["id"]+"/retry", method="POST")
assert c.await_terminal(j["id"])["status"] == "SUCCEEDED"
print("PASS: future scheduling, cancellation and manual retry")

stats = c.request("/api/jobs/stats")
assert stats["TOTAL"] >= 4
assert c.request("/api/jobs?status=SUCCEEDED&size=10")["total"] >= 3
try:
    c.submit("Invalid wait", "WAIT", {"milliseconds":-1})
    raise AssertionError("Expected invalid payload rejection")
except urllib.error.HTTPError as exc:
    assert exc.code == 400, exc.code
print("PASS: counts, filters, validation")
print("All smoke checks passed.")

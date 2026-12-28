"""Seed a controlled set of real jobs for the dashboard."""
import argparse
from datetime import datetime, timedelta, timezone
from client import Client

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--base", default="http://127.0.0.1:8080")
args = p.parse_args()
client = Client(args.base)
client.ready(60)
jobs = [
    ("Count words in a document", "WORD_COUNT", {"text":"TaskForge processes background work reliably."}, 4, 3, None),
    ("Calculate content checksum", "CHECKSUM", {"text":"hello world"}, 8, 3, None),
    ("Generate numeric report", "REPORT", {"values":[12,18,32,7,21]}, 6, 3, None),
    ("Retry a transient failure", "FAIL_ONCE", {}, 5, 3, None),
    ("Dead-letter a permanent failure", "FAIL_ALWAYS", {}, 7, 2, None),
    ("Simulate a background task", "WAIT", {"milliseconds":5000}, 2, 1, None),
    ("Schedule a future report", "REPORT", {"values":[5,10,15]}, 3, 2, (datetime.now(timezone.utc)+timedelta(minutes=2)).isoformat()),
]
for name, kind, payload, priority, attempts, run_at in jobs:
    j = client.submit(name, kind, payload, priority, attempts, run_at)
    print(j["id"], name, j["status"])
print("Open http://localhost:3000 to watch the jobs progress.")

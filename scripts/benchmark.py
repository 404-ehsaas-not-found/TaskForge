"""Measure end-to-end submit-to-observed-completion on your own machine.

This is a simple closed-loop workload, not a broker throughput benchmark. Polling
adds latency; the numbers include API calls and worker processing, and depend on
the configured worker count. No fabricated performance figures are printed.
"""
import argparse
import concurrent.futures
import math
import statistics
import time
from client import Client

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--base", default="http://127.0.0.1:8080")
parser.add_argument("--jobs", type=int, default=30)
parser.add_argument("--concurrency", type=int, default=6)
parser.add_argument("--duration-ms", type=int, default=100)
args = parser.parse_args()
if not 1 <= args.jobs <= 1000 or not 1 <= args.concurrency <= 50 or not 0 <= args.duration_ms <= 5000:
    parser.error("jobs 1–1000, concurrency 1–50, duration 0–5000ms required")
c = Client(args.base)
c.ready(60)

def run(i):
    submitted = time.monotonic()
    job = c.submit(f"Benchmark {i}", "WAIT", {"milliseconds":args.duration_ms}, max_attempts=2)
    done = c.await_terminal(job["id"], timeout=180)
    return done["status"], time.monotonic() - submitted

start = time.monotonic()
results = []
with concurrent.futures.ThreadPoolExecutor(max_workers=args.concurrency) as pool:
    for outcome in pool.map(run, range(args.jobs)):
        results.append(outcome)
elapsed = time.monotonic() - start
latencies = sorted(v for status, v in results if status == "SUCCEEDED")
print(f"Completed {len(results)} jobs in {elapsed:.2f}s; {len(latencies)} succeeded.")
print(f"Observed successful throughput: {len(latencies)/elapsed:.2f} jobs/s")
if latencies:
    print(f"Median submit-to-observed-completion: {statistics.median(latencies)*1000:.1f} ms")
    print(f"P95 submit-to-observed-completion: {latencies[math.ceil(.95*len(latencies))-1]*1000:.1f} ms")
print("Record your hardware, worker count, duration and concurrency alongside these results.")

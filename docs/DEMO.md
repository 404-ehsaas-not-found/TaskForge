# Interview demo plan (10 minutes)

The goal is to show a real job lifecycle, not just the dashboard appearance. Start the full stack first:

```bash
docker compose up -d --build --scale worker=2
docker compose ps
```

Open http://localhost:3000 and http://localhost:15672. Log into RabbitMQ with your local credentials. Open an extra terminal for `docker compose logs -f worker api`.

## Demo 1: a real result

Create a Numeric report job with `{"values":[12,18,32,7,21]}`. The result should contain count 5, sum 90, min 7, max 32 and mean 18. Inspect logs and the worker ID.

Explain: the REST endpoint inserted a job; the scheduler dispatched it asynchronously; a worker claimed it, executed and persisted its result; the dashboard polled the API.

## Demo 2: scheduling and priorities

Create a future report using the schedule field one minute ahead. Verify SCHEDULED before the chosen time. It becomes QUEUED then RUNNING and SUCCEEDED when eligible.

To observe waiting priority more clearly:
1. Stop workers with `docker compose stop worker` (API and broker keep running).
2. Submit three WAIT tasks, each with `{"milliseconds":3000}`, priorities 1, 9, and 5.
3. Inspect the job queue in the broker. Start **one** worker with `docker compose up -d --scale worker=1 worker`. For strict visual ordering, set WORKER_CONCURRENCY=1 in .env and recreate worker.
4. The priority-9 job should be eligible first, then priority-5, then priority-1 if all messages are waiting. Running jobs are not preempted. Normal concurrent dispatch may interleave starts; do not claim absolute ordering.
5. Restore the normal worker count and concurrency after this demonstration.

## Demo 3: retry

Create Transient failure demo with payload `{}` and max attempts 3. The first attempt intentionally fails, then the job enters RETRY_WAIT for 2 seconds and succeeds on attempt 2. Inspect WARN and INFO log entries.

## Demo 4: permanent failure + dead-letter queue

Create Permanent failure demo with max attempts 2. Watch the initial failure, retry and final FAILED state. In RabbitMQ management console, locate `taskforge.dead`. The scheduler publishes a failure JSON event after the final FAILED transaction. Inspect the event via the management console using the requeue option if you want to retain it.

Manual Retry resets attempts and returns the job to SCHEDULED; FAIL_ALWAYS still fails, because the handler deliberately always throws.

## Demo 5: cancellation

Create a job scheduled two minutes later. Cancel it from its detail panel. The final state is CANCELLED. Click Retry to schedule a new immediate attempt for that job record.

## Demo 6: recovery

In a controlled environment (not with important jobs), create several WAIT tasks. Killing a worker mid-execution requires timing because waits are capped at five seconds. To make the observation easier, set WORKER_CONCURRENCY=1 and LEASE_SECONDS=10 for the demo, recreate the stack, then:

```bash
docker compose ps worker
# Find running worker container name, then force terminate ONE local worker:
docker kill <worker-container-name>
docker compose up -d --scale worker=2 worker
```

The worker's unacknowledged message may redeliver. It cannot re-claim the RUNNING record. After the lease expires, the scheduler marks the attempt failed and retries or terminates based on remaining attempts. The exact winner may be timing-dependent; inspect job history rather than asserting a failure occurred.

## Demo 7: idempotency

Run `python scripts/smoke_test.py`. It repeats a submission with an identical Idempotency-Key and verifies the same ID, then deliberately reuses the key with different input and verifies 409 Conflict. It also checks a successful execution, retry, terminal failure, cancellation and list/stats API.

## Performance

Use `python scripts/benchmark.py --jobs 30 --concurrency 6 --duration-ms 100`. Compare worker count 1 vs 2 vs 4, keeping all other parameters constant. Run each more than once. Note that the tool polls every 400 ms per job and includes network/API polling overhead. A high job throughput number without its measured methodology is not a useful resume claim.

## Cleanup

Stop the stack using `docker compose down` when finished. Jobs persist in the PostgreSQL volume. Only reset with `docker compose down -v` if you are comfortable deleting all job data and broker messages.

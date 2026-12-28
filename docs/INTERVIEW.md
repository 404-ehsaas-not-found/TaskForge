# Interview preparation

Do not memorise a script without learning the code. Use this guide after running the application, adding a feature and practicing the demonstration.

## 30-second explanation

TaskForge is a distributed platform for scheduling and executing background jobs. I designed a REST API that persists jobs in PostgreSQL, a periodic scheduler that publishes eligible jobs to RabbitMQ, and independently scalable workers that process those messages. The system supports priority, retries, failure recovery, duplicate protection and execution history. A React dashboard provides monitoring and operational controls. The deployment uses Docker Compose, automated tests and a GitHub Actions CI workflow.

Only use first-person implementation claims after you have personally understood, verified and modified the relevant components.

## Code-reading order

| Step | File | What to explain |
|---|---|---|
| 1 | domain/CreateJob.java, Job.java, JobStatus.java | Request, job lifecycle and result |
| 2 | api/JobController.java | Route definitions and request validation |
| 3 | db/migration/V1__taskforge.sql | Entity relationship, constraints and indexes |
| 4 | service/JobStore.java (create/list) | Parameterised SQL and idempotency |
| 5 | service/JobScheduler.java, SchedulerLease.java | Polling, Redis advisory lock and fallback |
| 6 | JobStore.dispatchOne, MessagePublisher.java | Lock row, dispatch token, publisher confirm and commit |
| 7 | service/JobWorker.java, JobStore.claim | Delivery, database atomic claim, consumer acknowledgements |
| 8 | TaskExecutor.java, JobStore.succeed/fail | Real handler, result, retries, exception boundary |
| 9 | JobStore.recoverOne/publishFailureOne | Crash recovery and failure outbox |
| 10 | frontend/src/api.ts, App.tsx | Fetch API, polling, status changes and UI |
| 11 | compose.yaml and .github/workflows/ci.yml | Deployment, service separation, CI |
| 12 | backend/src/test and scripts/ | Assertions, test strategy and benchmark methodology |

## Likely follow-up questions and answers

**1. Why asynchronous processing?**
A long-running task in an HTTP handler ties up request resources. By persisting and enqueueing a job, submission is decoupled from execution and a worker pool can scale independently.

**2. Why RabbitMQ rather than Kafka?**
RabbitMQ models work queues naturally: acknowledgements, work distribution, priorities and dead-lettering. Kafka is excellent for replayable event streams and high-throughput log processing; its partition offset model is not the task-queue model used here.

**3. Why PostgreSQL and not just Redis or RabbitMQ?**
Durable job lifecycle, result history, searchable status and relational constraints belong in PostgreSQL. Redis is an advisory scheduler lock. RabbitMQ transports work rather than serving as the source of truth.

**4. Is this a microservices architecture?**
It is a distributed application with independent API/scheduler and worker processes from a shared codebase and shared database. It is not a set of independent domain microservices with separate data ownership. Keeping the codebase together reduces operational complexity.

**5. How does the scheduler find jobs?**
It uses an indexed query for due SCHEDULED/RETRY_WAIT records, ordered by priority and due time, then selects one row with FOR UPDATE SKIP LOCKED. PostgreSQL locks are released when the transaction ends.

**6. Does a scheduler always have to use Redis?**
No. Redis SET NX with TTL reduces overlapping poll cycles in a multi-replica setup. The unique value and compare-and-delete Lua release avoid removing an expired lease held by a successor. PostgreSQL row locks preserve correctness even if Redis is unavailable or the lease expires.

**7. Explain transactions and message publication.**
The scheduler locks a due row, sets QUEUED and dispatch token, publishes and waits for confirmation, then commits. The worker locks by ID before checking its token. If publish fails, the transaction rolls back. This is not atomic across PostgreSQL and RabbitMQ, so stale delivery and reconciliation are necessary.

**8. What is idempotency?**
Repeating an identical action has the same committed effect. HTTP idempotency keys return the existing job; dispatch token and state checks prevent duplicate delivery from claiming the same job. Execution tokens fence stale completions. Deterministic task handlers avoid external side effects.

**9. What happens if two workers receive duplicate messages?**
The first conditional claim changes the state to RUNNING and records its unique execution token. The second sees no valid QUEUED record with that dispatch token and acknowledges the stale delivery.

**10. Can a job execute twice?**
Yes. At-least-once delivery and timeout recovery permit re-execution after a worker crash. Tokens prevent a late attempt from overwriting a newer committed result, but external effects would need their own idempotency. Do not claim exactly-once execution.

**11. How do you recover from a worker crash?**
Each RUNNING attempt has a fixed lease. When a worker dies, the unacknowledged delivery can requeue; it cannot claim a RUNNING row. The scheduler discovers an expired lease and transitions to RETRY_WAIT or FAILED. The next dispatch gets a new token.

**12. Why not interrupt a running job on cancellation?**
Remote interruption is timing-sensitive and may leave external effects. This prototype cancels only pending/queued/retry-wait jobs; running cancellation would need cooperative cancellation and handler support.

**13. What are retry and dead-letter queues?**
The retry state is stored in PostgreSQL with next_run_at. Exponential backoff prevents immediate repeated failures. When attempts are exhausted, the FAILED transaction also creates a failure_outbox record; a relay publishes the failure event to taskforge.dead. Invalid broker messages are rejected to that queue using RabbitMQ dead-letter routing.

**14. What is the outbox pattern?**
Store an event inside the same database transaction as the state change; separately relay it to the broker. The final failure event is never lost just because RabbitMQ is temporarily unavailable. The event ID lets a downstream consumer deduplicate a re-published event. Dispatch uses synchronous confirms plus reconciliation instead of a dispatch outbox.

**15. What makes this concurrent?**
Rabbit listener containers create configurable consumer threads in each worker process. Multiple containers can consume from the same queue. Database state changes use transactions and unique tokens rather than shared in-memory locks.

**16. Does higher priority guarantee earlier completion?**
No. It determines due-row selection and waiting-message preference. Once a job is running, it cannot be preempted. Task duration and multiple worker threads influence completion order.

**17. What is a database index and why index due jobs?**
An index reduces scanning work to locate relevant rows. The partial due index includes priority and scheduling fields for SCHEDULED/RETRY_WAIT jobs; terminal rows need not occupy that index. Explain that index performance must be measured with actual EXPLAIN ANALYZE, not assumed.

**18. How do you scale the system?**
Scale worker containers and threads first. Observe queue depth, database connections, job latency and contention. At much higher load, separate scheduling and relay, use batched confirms, optimise indexes, adopt high-availability replicated infrastructure and set resource limits.

**19. How do you test it?**
Pure task and retry tests; mocked worker tests verify ACK/NACK behaviour; real-service Testcontainers lifecycle tests; a smoke script drives the HTTP API and a benchmark compares configurations. Test success paths and failure cases.

**20. Are the API and dashboards secure?**
They are loopback-only local development services and no authentication is implemented. Before public access, add auth/RBAC, TLS, secrets, limits, retention and infrastructure isolation. Keep this limitation explicit.

## Demonstrate ownership

Once everything runs on your laptop, personally implement at least one meaningful feature:
- Add an allowlisted JSON transform handler with validation and tests.
- Write a test that demonstrates scheduling a future job and waiting until it becomes eligible.
- Improve the retry configuration, dashboard chart or request idempotency handling.
- Add retention policies with tests.
- Compare the query plan before and after an index change on generated data.

Do not pretend a generated project was manually written from scratch. Be prepared to explain AI-assisted development, the changes you personally made, the failures you encountered and how you verified correctness.

## Resume entry (adapt only after verification)

**TaskForge — Distributed Job Scheduling and Execution Platform**
Java, Spring Boot, RabbitMQ, PostgreSQL, Redis, React, Docker, GitHub Actions

- Developed an asynchronous job execution platform with priority-based scheduling, independently scalable workers, and durable lifecycle monitoring.
- Implemented transactional job claims, idempotent API submission, exponential backoff, failure-event outbox and lease-based recovery.
- Containerised the API, workers and dashboard with Docker Compose; added unit/integration tests and CI.

After running controlled benchmarks, replace a generic bullet with your real measured result, e.g. "Measured ___ jobs/s with ___ workers on ___ hardware for ___ workload." Do not invent performance improvements.

## Technical fundamentals this project supports

DSA: prioritisation, parsing and hash functions. OS: threads, concurrency, synchronisation, processes, crash recovery. DBMS: ACID, indexes, row locks, constraints and isolation. Networks: HTTP, AMQP, connections and delivery acknowledgement. Software engineering: roles, modularity, state machine, contracts, testing and CI.

The project is a strong fit for general backend and enterprise software interviews. It is not a substitute for C/C++, firmware or semiconductor-domain preparation for specialised roles.

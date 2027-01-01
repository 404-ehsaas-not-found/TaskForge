# TaskForge 

[![TaskForge CI](https://github.com/404-ehsaas-not-found/TaskForge/actions/workflows/ci.yml/badge.svg)](https://github.com/404-ehsaas-not-found/TaskForge/actions/workflows/ci.yml)

**Distributed Job Scheduling and Execution Platform**

TaskForge is an individual software engineering portfolio project. It accepts background jobs, schedules them for immediate or future execution, distributes work across independently scalable workers, persists the execution lifecycle, retries failures and exposes results through a React dashboard and REST API.

Use it to demonstrate real backend engineering: thread-safe execution, database transactions, asynchronous messaging, priority scheduling, failure recovery, idempotency, testing and containerisation.

## Quick start (recommended)

Prerequisites: Docker Desktop (Windows/macOS) or Docker Engine with the Compose v2 plugin (Linux), Git, and an internet connection for the first build. Python 3 is optional for demo scripts. You do **not** need to install Java, Node.js, PostgreSQL, RabbitMQ or Redis separately when using Docker.

1. Extract this archive and open a terminal inside the `TaskForge` directory (the directory containing `compose.yaml`).
2. Start Docker Desktop, then run:

   ```bash
   docker compose up -d --build --scale worker=2
   docker compose ps
   ```

3. Wait for the first build and application startup to finish. Open **http://localhost:3000**.
4. Create a job using one of the sample payloads, or seed a set of examples:

   ```bash
   python scripts/demo.py
   ```

   On Windows you may need to use `py scripts/demo.py`; on Linux, `python3 scripts/demo.py`.

| Service | Local address |
|---|---|
| Dashboard | http://localhost:3000 |
| REST API | http://localhost:8080/api/jobs |
| Health | http://localhost:8080/actuator/health |
| RabbitMQ management | http://localhost:15672 (user: `taskforge`, password: `taskforge_dev` unless overridden) |

The dashboard refreshes job state every two seconds. All published ports are bound to loopback by default; this is a single-user local demonstration, not an internet-facing SaaS.

Stop without deleting jobs:

```bash
docker compose down
```

**Warning:** `docker compose down -v` permanently removes local database and broker volumes. Do not use it unless you intend to reset the demo.

See [Windows and local development setup](docs/SETUP.md) for port conflicts, IDE steps and troubleshooting.

## What it implements

- Immediate or one-time future execution. Each submitted job has a priority from 0 to 9 and 1–5 maximum attempts.
- PostgreSQL-based scheduling with ordered selection and transactional row locking.
- RabbitMQ classic priority queue, persistent messages, publisher confirms, manual acknowledgements and a dead-letter queue.
- Independent concurrent worker replicas; no need to run the API on each worker.
- Durable job state, execution logs and JSON results.
- Exponential retry delays (2, 4, 8, 16 seconds), terminal failure events and manual retry.
- Request idempotency using an optional `Idempotency-Key`; atomic worker claims with dispatch and execution tokens.
- Execution leases and queued-job reconciliation after failures.
- Redis advisory scheduler coordination, with safe PostgreSQL fallback if Redis is unavailable.
- React dashboard for job creation, search, filtering, pagination, cancellation, retry and execution history.
- Spring Boot Actuator health and metrics, Flyway migrations, Docker Compose, JUnit, Testcontainers, GitHub Actions, a smoke test and a benchmark script.

### Supported tasks

TaskForge deliberately runs a **whitelist of bounded, deterministic task handlers** instead of arbitrary user-supplied code, URLs or shell commands.

| Type | Example payload | Behaviour |
|---|---|---|
| `WORD_COUNT` | `{"text":"one two three"}` | Whitespace-separated word count and Unicode code-point count |
| `CHECKSUM` | `{"text":"abc"}` | SHA-256 digest |
| `REPORT` | `{"values":[10,20,30]}` | Count, sum, min, max and mean |
| `WAIT` | `{"milliseconds":3000}` | Wait for 0–5000 ms; illustrates concurrency |
| `FAIL_ONCE` | `{}` | Intentionally fails attempt 1, succeeds on attempt 2 |
| `FAIL_ALWAYS` | `{}` | Intentionally fails every attempt to demonstrate retry and dead-letter events |

The two failure handlers are intentional demonstration tools, not production tasks.

## Application Screenshots

### Job Monitoring Dashboard
![Dashboard](docs/screenshots/dashboard.png)

### Job Execution Details
![Job Details](docs/screenshots/job-details.png)

### Automatic Retry and Execution History
![Execution History](docs/screenshots/execution-history.png)

### RabbitMQ Queue Management
![RabbitMQ](docs/screenshots/rabbitmq-queues.png)  docker compose up -d --scale worker=2

## Architecture

```mermaid
flowchart LR
  UI[React dashboard] --> API[Spring Boot REST API]
  API --> PG[(PostgreSQL)]
  Scheduler[Scheduler / recovery loop] --> PG
  Scheduler -. advisory lease .-> R[(Redis)]
  Scheduler -->|confirmed publish| Q[RabbitMQ priority queue]
  Q --> W1[Worker 1]
  Q --> W2[Worker 2]
  W1 --> PG
  W2 --> PG
  Scheduler -->|failure outbox event| DLQ[Dead-letter queue]
```

API and worker use the same Java source and container image, with different environment flags. PostgreSQL is the authoritative job store. RabbitMQ carries only a job ID and dispatch token, not the payload. The scheduler holds a row lock while it waits for the broker to confirm delivery; after the transaction commits, a worker can claim the job.

### Lifecycle

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED
    SCHEDULED --> QUEUED: due + broker confirms
    QUEUED --> RUNNING: worker claims
    RUNNING --> SUCCEEDED: result committed
    RUNNING --> RETRY_WAIT: error or expired lease, attempts left
    RETRY_WAIT --> QUEUED: backoff elapsed
    RUNNING --> FAILED: attempts exhausted
    QUEUED --> SCHEDULED: queued timeout
    SCHEDULED --> CANCELLED
    QUEUED --> CANCELLED
    RETRY_WAIT --> CANCELLED
    FAILED --> SCHEDULED: manual retry
    CANCELLED --> SCHEDULED: manual retry
```

See [architecture deep dive](docs/ARCHITECTURE.md) for transactions, failure scenarios and trade-offs.

## Tech stack

Java 21 (also runnable with a compatible later JDK), Spring Boot 3.5.8, Spring JDBC, RabbitMQ 4.1, PostgreSQL 16, Redis 7.4, Flyway, React 19, TypeScript, Vite, Nginx, Docker Compose, JUnit, Mockito, Testcontainers, GitHub Actions.

Java 21 is the build target for broad JDK and deployment compatibility; using Java 25 on your laptop does not require changing the project target. Versions are pinned for reproducibility, not asserted to be the newest available.

## Repository map

```text
TaskForge/
├── backend/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/taskforge/
│       │   ├── api/              REST endpoints and input errors
│       │   ├── config/           RabbitMQ queue topology
│       │   ├── domain/           DTOs, job types, states
│       │   └── service/          Scheduler, worker, persistence, tasks
│       ├── main/resources/
│       │   ├── application.yml   All runtime configuration
│       │   └── db/migration/     SQL schema and indexes
│       └── test/                 Unit, mocked-worker and container tests
├── frontend/
│   ├── src/                      Dashboard, styles, API client and types
│   ├── package.json
│   ├── package-lock.json
│   ├── nginx.conf
│   └── Dockerfile
├── scripts/                      API demo, smoke test, benchmark, HTTP requests
├── docs/                         Setup, architecture, API, interview and GitHub guides
├── .github/workflows/ci.yml
├── .env.example
├── .gitignore
└── compose.yaml
```

## Test and measure

With Docker Desktop running:

```bash
cd backend
mvn verify
cd ../frontend
npm ci
npm run build
```

A Java 21+ **JDK** and Maven 3.9+ are required for local Maven commands; a JRE alone is insufficient. Node.js 22+ is recommended for local dashboard builds. Unit tests run with `mvn test`; `mvn verify` additionally runs the Docker-backed integration tests (skipped by Testcontainers if no Docker exists). The optional real-PostgreSQL-only suite requires an explicit disposable database URL; see [VALIDATION.md](docs/VALIDATION.md).

With the full Compose stack running:

```bash
python scripts/smoke_test.py
python scripts/benchmark.py --jobs 30 --concurrency 6 --duration-ms 100
docker compose up -d --scale worker=4
python scripts/benchmark.py --jobs 30 --concurrency 6 --duration-ms 100
```

Benchmark results are generated on your machine, not invented claims. Record worker count, hardware, input parameters and multiple runs before comparing throughput. The script measures end-to-end submit-to-observed-completion, including polling. It does not measure maximum broker capacity.

## Project documentation

- [SETUP.md](docs/SETUP.md) — Windows/Docker Desktop, IDE setup and troubleshooting
- [ARCHITECTURE.md](docs/ARCHITECTURE.md) — state machine, schema, reliability and limits
- [API.md](docs/API.md) — endpoints and example requests
- [DEMO.md](docs/DEMO.md) — complete demonstration and failure scenarios
- [INTERVIEW.md](docs/INTERVIEW.md) — explanation, code-reading order and follow-up questions
- [GITHUB.md](docs/GITHUB.md) — repository publishing, CI and hosting considerations
- [VALIDATION.md](docs/VALIDATION.md) — what was and wasn't verified in the creation environment

## Performance Benchmarking

Conducted a scalability benchmark using 60 simulated
one-second background jobs, with 12 concurrent clients
and 2 consumer threads per worker.

| Metric | 1 Worker | 2 Workers | 4 Workers |
|---|---:|---:|---:|
| Execution Time (s) | 30.80 | 16.07 | 9.03 |
| Throughput (jobs/s) | 1.95 | 3.73 | 6.64 |
| Median Latency (ms) | 6107.1 | 2899.5 | 1628.8 |
| P95 Latency (ms) | 6204.4 | 3319.6 | 2458.9 |

### Key Findings

- 3.41x throughput when scaling from 1 to 4 workers.
- 70.7% reduction in total execution time.
- 73.3% reduction in median latency.
- 60.4% reduction in P95 latency.

These results represent an initial local benchmark
using simulated waiting tasks.

## Security Architecture

TaskForge provides a protected deployment configuration that strengthens
application security without compromising development convenience.

| Security Feature | Implementation |
|---|---|
| Authentication | Nginx Basic Authentication with bcrypt-hashed credentials |
| CSRF Mitigation | Custom request header enforcement for state-changing operations |
| API Rate Limiting | 10 requests/second per observed client IP with a burst allowance of 20 |
| Network Isolation | Backend and infrastructure services have no published host ports |
| Credential Management | Independently generated credentials supplied through environment configuration |
| Input Validation | Rejection of malformed requests and invalid job configurations |
| Secret Protection | Sensitive configuration files excluded from version control |

The protected deployment exposes only the Nginx gateway through a
loopback-bound host port. Backend services communicate through the
internal Docker network.

HTTPS termination is required before exposing the application publicly.

## Reliability and Fault Tolerance

TaskForge implements distributed execution and recovery mechanisms
to maintain reliable job processing during worker failures.

| Mechanism | Description |
|---|---|
| Horizontal Scaling | Multiple workers consume jobs concurrently |
| Worker Failover | Available workers continue processing when another worker fails |
| Durable Queuing | Pending jobs remain queued during worker outages |
| Lease-Based Recovery | Interrupted jobs can be recovered after lease expiration |
| Automatic Retries | Failed jobs are retried within configured attempt limits |
| Dead-Letter Queue | Exhausted jobs generate failure events for further inspection |
| Persistent Storage | PostgreSQL and RabbitMQ data survive normal container recreation |

### Fault Tolerance Testing

| Test Scenario | Observed Result |
|---|---|
| Single worker failure | Remaining worker successfully processed three submitted jobs |
| Complete worker outage | Three submitted jobs remained queued |
| Worker restoration | All three queued jobs completed without manual resubmission |
| Interrupted job execution | Lease-based recovery completed successfully |
| Application restart | Existing job records and execution history were retained |
| Transient failure | Job recovered successfully on attempt 2 of 3 |
| Permanent failure | Job failed after 3 attempts and generated a dead-letter event |

These tests demonstrate recovery from selected failure scenarios.
They do not establish exactly-once execution or infrastructure-level
high availability.

## Resource Management

The protected deployment supports an optional Docker Compose
resource configuration that limits container memory consumption.

| Service | Memory Limit |
|---|---:|
| PostgreSQL | 512 MiB |
| RabbitMQ | 768 MiB |
| Redis | 128 MiB |
| API | 1 GiB |
| Worker (per instance) | 1 GiB |
| Nginx Frontend | 128 MiB |
| Total with two workers | 4.5 GiB |

RabbitMQ health-check frequency was reduced from once every 5 seconds
to once every 30 seconds to reduce health-check overhead.

Initial functional testing confirmed successful job execution with
no observed container restarts or out-of-memory terminations.

## Security Testing Results

Security controls were evaluated through local HTTP requests,
container inspection and functional testing.

| Test | Result |
|---|---|
| Unauthenticated frontend access | HTTP 401 |
| Unauthenticated API access | HTTP 401 |
| Invalid credentials | HTTP 401 |
| Valid credentials | HTTP 200 |
| Missing CSRF header | HTTP 403 |
| Incorrect CSRF header | HTTP 403 |
| Valid CSRF header with invalid payload | HTTP 400 |
| Network isolation | Only the Nginx gateway has a published host port |
| Input validation | Invalid requests rejected |
| Secret leakage checks | Targeted checks completed |

### API Rate Limiting Benchmark

A controlled burst of 100 authenticated asynchronous GET requests
was submitted to the API gateway.

| Metric | Result |
|---|---:|
| Total requests | 100 |
| Accepted requests (HTTP 200) | 22 |
| Rate-limited requests (HTTP 429) | 78 |
| Rejection percentage | 78% |
| Recovery request | HTTP 200 |

Nginx logs confirmed that excessive requests were rejected by the
configured rate-limiting zone.

The benchmark demonstrates controlled burst rejection and subsequent
recovery, rather than comprehensive DDoS resistance.

## Limitations and scope

- This is a portfolio-grade local prototype, not a production service. It has no authentication or tenant isolation. Do not expose the API, management console or database to the public internet.
- No exactly-once external side-effect guarantee. The handlers are deterministic and side-effect-free. At-least-once delivery and transactional tokens protect committed results, not arbitrary external systems.
- The execution lease is fixed; the task whitelist has a maximum 5-second wait. Longer jobs would need lease heartbeats and task-specific timeouts.
- Priorities apply to queued work and database selection; they do not preempt jobs already running, and sustained high-priority work may starve lower-priority work.
- Queued-timeout recovery may cause harmless duplicate/stale deliveries under a long backlog. The classic queue and single broker/database are not highly available.
- Scheduling is one-time; recurring cron jobs, forced running-job cancellation, distributed tracing, webhooks and public-cloud infrastructure are future improvements.
- Job history and failed-event queues have no automatic retention policy yet. Do not submit real private or confidential data.

Use this as a learning implementation: review, run, modify and benchmark it before representing it on your resume.

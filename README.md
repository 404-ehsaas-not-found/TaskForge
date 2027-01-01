# TaskForge

[![TaskForge CI](https://github.com/404-ehsaas-not-found/TaskForge/actions/workflows/ci.yml/badge.svg)](https://github.com/404-ehsaas-not-found/TaskForge/actions/workflows/ci.yml)

**Distributed Job Scheduling and Execution Platform**

TaskForge is an individual software engineering portfolio project designed to demonstrate distributed systems, asynchronous job processing, horizontal scalability, transactional consistency, fault tolerance and secure containerized deployment.

The platform accepts background jobs, schedules them for immediate or future execution, distributes work across independently scalable workers, persists the execution lifecycle, automatically retries failures and exposes execution results through a React dashboard and REST API.

## Key Features

- Immediate and one-time future job scheduling.
- Priority-based job execution with configurable retry limits.
- Distributed asynchronous processing using RabbitMQ.
- Independently scalable worker replicas.
- PostgreSQL-based scheduling with transactional row locking.
- Persistent job state, execution history and JSON results.
- Automatic retries with exponential backoff.
- Dead-letter queue for terminal failure events.
- Request idempotency and atomic worker claims.
- Lease-based recovery of interrupted jobs.
- Queued-job reconciliation after failures.
- Redis-based scheduler coordination with PostgreSQL fallback.
- Interactive dashboard for job creation, monitoring, filtering, cancellation and retry.
- Protected deployment with authentication, CSRF mitigation, API rate limiting and network isolation.
- Configurable container memory limits.
- Automated testing and continuous integration using GitHub Actions.

## Tech Stack

| Category | Technologies |
|---|---|
| Programming Languages | Java 21, TypeScript, Python |
| Backend | Spring Boot 3.5.8, Spring JDBC |
| Frontend | React 19, TypeScript, Vite |
| Database | PostgreSQL 16 |
| Message Broker | RabbitMQ 4.1 |
| Distributed Coordination | Redis 7.4 |
| Database Migrations | Flyway |
| Reverse Proxy and Security Gateway | Nginx |
| Containerization | Docker, Docker Compose |
| Testing | JUnit, Mockito, Testcontainers |
| CI/CD | GitHub Actions (Continuous Integration) |
| Monitoring | Spring Boot Actuator, Docker Stats |

Java 21 is the build target for broad JDK and deployment compatibility. A compatible later JDK can also be used for local development without changing the project target.

Technology versions are pinned for reproducibility rather than asserted to be the latest available.

## Application Screenshots

### Job Monitoring Dashboard

![Dashboard](docs/screenshots/dashboard.png)

### Job Execution Details

![Job Details](docs/screenshots/job-details.png)

### Automatic Retry and Execution History

![Execution History](docs/screenshots/execution-history.png)

### RabbitMQ Queue Management

![RabbitMQ](docs/screenshots/rabbitmq-queues.png)

## System Architecture

```mermaid
flowchart LR
    Client[Browser / REST Client] --> N[Nginx Gateway]
    N --> UI[React Dashboard]
    N --> API[Spring Boot REST API]

    API --> PG[(PostgreSQL)]

    Scheduler[Scheduler / Recovery Loop] --> PG
    Scheduler -. Advisory Lease .-> R[(Redis)]
    Scheduler -->|Confirmed Publish| Q[RabbitMQ Priority Queue]

    Q --> W1[Worker 1]
    Q --> W2[Worker 2]
    Q --> WN[Worker N]

    W1 --> PG
    W2 --> PG
    WN --> PG

    Scheduler -->|Failure Outbox Event| DLQ[Dead-Letter Queue]
```

### Architecture Components

| Component | Responsibility |
|---|---|
| React Dashboard | Job submission, monitoring and execution history |
| Nginx Gateway | Frontend delivery, reverse proxy and protected deployment security controls |
| Spring Boot API | Job management, validation and REST endpoints |
| Scheduler | Scheduled dispatch, retry scheduling and failure recovery |
| RabbitMQ | Asynchronous message delivery and priority-based queuing |
| Workers | Concurrent background job execution |
| PostgreSQL | Authoritative job state, execution history and results |
| Redis | Advisory scheduler coordination |
| Dead-Letter Queue | Terminal failure event storage |

The API and workers use the same Java source and container image, with different environment flags controlling their responsibilities.

PostgreSQL is the authoritative job store. RabbitMQ carries a job ID and dispatch token rather than the complete task payload.

The scheduler holds a transactional row lock while waiting for broker confirmation. After the transaction commits, a worker can claim the job.

In protected deployment mode, Nginx enforces authentication, CSRF header validation and API rate limiting. Backend and infrastructure services communicate through the internal Docker network without published host ports.

See [Architecture Deep Dive](docs/ARCHITECTURE.md) for additional information about transactions, failure scenarios and architectural trade-offs.

## Job Execution Lifecycle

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

### Scheduling and Execution

- Jobs can be scheduled for immediate or one-time future execution.
- Each submitted job has a priority from 0 to 9.
- Maximum execution attempts can be configured from 1 to 5.
- PostgreSQL performs ordered job selection using transactional row locking.
- RabbitMQ uses a classic priority queue, persistent messages, publisher confirms and manual acknowledgements.
- Workers independently claim and execute available jobs.
- Execution results and lifecycle events are persisted in PostgreSQL.
- Failed jobs are retried using exponential delays of 2, 4, 8 and 16 seconds, subject to the configured attempt limit.
- Exhausted jobs generate terminal failure events.
- Failed and cancelled jobs can be manually retried.

### Concurrency and Consistency

TaskForge uses an optional `Idempotency-Key` to support request idempotency.

Atomic worker claims, dispatch tokens and execution tokens help prevent duplicate or stale deliveries from incorrectly updating committed job results.

Execution leases and queued-job reconciliation support recovery from interrupted execution and delayed message processing.

Redis provides advisory scheduler coordination, with PostgreSQL-based coordination remaining available if Redis is unavailable.

## Supported Tasks

TaskForge deliberately executes a whitelist of bounded, deterministic task handlers instead of arbitrary user-supplied code, URLs or shell commands.

| Task Type | Example Payload | Behaviour |
|---|---|---|
| `WORD_COUNT` | `{"text":"one two three"}` | Whitespace-separated word count and Unicode code-point count |
| `CHECKSUM` | `{"text":"abc"}` | SHA-256 digest |
| `REPORT` | `{"values":[10,20,30]}` | Count, sum, minimum, maximum and mean |
| `WAIT` | `{"milliseconds":3000}` | Wait for 0–5000 ms to demonstrate concurrency |
| `FAIL_ONCE` | `{}` | Intentionally fails attempt 1 and succeeds on attempt 2 |
| `FAIL_ALWAYS` | `{}` | Intentionally fails every attempt to demonstrate retries and terminal failure handling |

The two failure handlers are intentional demonstration tools rather than production tasks.

## Performance Benchmarking

A local scalability benchmark was conducted using 60 simulated one-second background jobs, 12 concurrent clients and two consumer threads per worker.

### Benchmark Environment

| Parameter | Configuration |
|---|---|
| Processor | AMD Ryzen 7 7735HS |
| System Memory | 16 GB |
| Operating System | Windows |
| Container Runtime | Docker Desktop |
| Workload | Simulated one-second waiting tasks |
| Total Jobs | 60 |
| Concurrent Clients | 12 |
| Consumer Threads per Worker | 2 |
| Worker Configurations | 1, 2 and 4 |

### Benchmark Results

| Metric | 1 Worker | 2 Workers | 4 Workers |
|---|---:|---:|---:|
| Total Execution Time (s) | 30.80 | 16.07 | 9.03 |
| Throughput (jobs/s) | 1.95 | 3.73 | 6.64 |
| Median Latency (ms) | 6107.1 | 2899.5 | 1628.8 |
| P95 Latency (ms) | 6204.4 | 3319.6 | 2458.9 |

### Throughput Comparison

```text
1 Worker   | ██████               1.95 jobs/s
2 Workers  | ███████████          3.73 jobs/s
4 Workers  | ████████████████████ 6.64 jobs/s
```

### Key Findings

Scaling from one worker to four workers achieved:

- **3.41x improvement in throughput.**
- **70.7% reduction in total execution time.**
- **73.3% reduction in median latency.**
- **60.4% reduction in P95 latency.**

These results demonstrate the benefits of horizontal worker scaling for the tested workload.

The benchmark measures end-to-end submission-to-observed-completion latency, including polling. It represents an initial local benchmark using simulated waiting tasks rather than maximum broker capacity, CPU-intensive workloads or production traffic.

## Reliability and Fault Tolerance

TaskForge implements distributed execution and recovery mechanisms to maintain reliable job processing during selected worker failure scenarios.

### Reliability Mechanisms

| Mechanism | Description |
|---|---|
| Horizontal Scaling | Multiple workers consume jobs concurrently |
| Worker Failover | Available workers continue processing when another worker fails |
| Durable Queuing | Pending jobs remain queued during worker outages |
| Lease-Based Recovery | Interrupted jobs can be recovered after lease expiration |
| Automatic Retries | Failed jobs are retried within configured attempt limits |
| Exponential Backoff | Retry delays increase between unsuccessful attempts |
| Dead-Letter Queue | Exhausted jobs generate terminal failure events |
| Request Idempotency | Optional idempotency keys support duplicate request handling |
| Execution Tokens | Atomic claims protect committed job results from stale execution attempts |
| Persistent Storage | PostgreSQL and RabbitMQ data survive normal container recreation |

### Fault Tolerance Testing

| Test Scenario | Observed Result |
|---|---|
| Single Worker Failure | Remaining worker successfully processed three submitted jobs |
| Complete Worker Outage | Three submitted jobs remained queued |
| Worker Restoration | All three queued jobs completed without manual resubmission |
| Interrupted Job Execution | Lease-based recovery completed successfully |
| Application Restart | Existing job records and execution history were retained |
| Transient Failure | Job recovered successfully on attempt 2 of 3 |
| Permanent Failure | Job failed after 3 attempts and generated a dead-letter event |

These tests demonstrate recovery from selected application and worker failure scenarios.

They do not establish exactly-once execution, infrastructure-level high availability or recovery from every possible failure condition.

## Security Architecture

TaskForge provides a protected deployment configuration that strengthens application security while preserving development convenience.

| Security Feature | Implementation |
|---|---|
| Authentication | Nginx Basic Authentication with bcrypt-hashed credentials |
| CSRF Mitigation | Custom request header enforcement for state-changing operations |
| API Rate Limiting | 10 requests/second per observed client IP with a burst allowance of 20 |
| Network Isolation | Backend and infrastructure services have no published host ports |
| Credential Management | Independently generated credentials supplied through environment configuration |
| Input Validation | Rejection of malformed requests and invalid job configurations |
| Secret Protection | Sensitive configuration files excluded from version control |
| Restricted Task Execution | Whitelist of supported task handlers |

### Protected Deployment Architecture

```mermaid
flowchart TD
    Client[Browser / REST Client]
    Client -->|localhost:3000| Gateway[Nginx Gateway]

    Gateway --> Auth[Basic Authentication]
    Auth --> Security[CSRF Header Enforcement and Rate Limiting]

    Security --> API[Spring Boot API]
    Gateway --> UI[React Dashboard]

    subgraph Docker Network
        API --> PG[(PostgreSQL)]
        API --> MQ[RabbitMQ]
        API --> Redis[(Redis)]
        MQ --> Workers[Worker Replicas]
        Workers --> PG
    end
```

The protected deployment exposes only the Nginx gateway through a loopback-bound host port.

Backend and infrastructure services do not publish host ports, reducing direct access to internal components.

### Authentication

Nginx protects dashboard and API access using Basic Authentication.

Gateway passwords are stored as bcrypt hashes in a local authentication file that is excluded from version control.

### CSRF Mitigation

State-changing API requests must contain the following custom header:

```http
X-TaskForge-Request: 1
```

Requests with missing or incorrect header values are rejected by the gateway.

This mechanism mitigates conventional browser-based cross-site request forgery when cross-origin permissions remain restrictive.

### API Rate Limiting

| Parameter | Configuration |
|---|---|
| Request Rate | 10 requests/second |
| Burst Allowance | 20 requests |
| Rate-Limiting Key | Observed Client IP Address |
| Rejection Status | HTTP 429 |
| Delay Policy | `nodelay` |
| Protected Endpoints | `/api/` |

### Network Isolation

| Service | Default Development Host Port | Protected Host Port |
|---|---:|---:|
| Nginx Frontend | 3000 | 3000 |
| Spring Boot API | 8080 | Not Published |
| PostgreSQL | 5432 | Not Published |
| RabbitMQ | 5672 | Not Published |
| RabbitMQ Management | 15672 | Not Published |
| Redis | 6379 | Not Published |
| Workers | Not Published | Not Published |

Published development ports and the protected gateway port are bound to loopback.

HTTPS termination is required before exposing the application publicly.

## Security Testing Results

Security controls were evaluated through local HTTP requests, container inspection and functional testing.

| Test | Result |
|---|---|
| Unauthenticated Frontend Access | HTTP 401 |
| Unauthenticated API Access | HTTP 401 |
| Invalid Credentials | HTTP 401 |
| Valid Credentials | HTTP 200 |
| Missing CSRF Header | HTTP 403 |
| Incorrect CSRF Header | HTTP 403 |
| Valid CSRF Header with Invalid Payload | HTTP 400 |
| Authenticated GET without CSRF Header | HTTP 200 |
| Network Isolation | Only the Nginx gateway has a published host port |
| Input Validation | Invalid requests rejected |
| Secret Leakage Checks | Targeted checks completed |

### API Rate Limiting Benchmark

A controlled burst of 100 authenticated asynchronous GET requests was submitted to the API gateway.

| Metric | Result |
|---|---:|
| Total Requests | 100 |
| Accepted Requests (HTTP 200) | 22 |
| Rate-Limited Requests (HTTP 429) | 78 |
| Rejection Percentage | 78% |
| Recovery Request | HTTP 200 |

```text
Accepted      | ████                 22%
Rate Limited  | ████████████████     78%
```

Nginx logs confirmed that excessive requests were rejected by the configured `taskforge_api` rate-limiting zone.

Normal API access resumed after the request burst subsided.

This benchmark demonstrates controlled burst rejection and subsequent recovery rather than comprehensive DDoS resistance.

The security tests are targeted functional checks and do not constitute a comprehensive penetration test or security audit.

## Resource Management

TaskForge supports an optional Docker Compose resource configuration that limits container memory consumption.

### Container Memory Limits

| Service | Memory Limit |
|---|---:|
| PostgreSQL | 512 MiB |
| RabbitMQ | 768 MiB |
| Redis | 128 MiB |
| Spring Boot API | 1 GiB |
| Worker (per instance) | 1 GiB |
| Nginx Frontend | 128 MiB |
| **Total with Two Workers** | **4.5 GiB** |

The memory limits are configured through `compose.resources.yaml`.

RabbitMQ health-check frequency was reduced from once every 5 seconds to once every 30 seconds to reduce health-check overhead.

Initial functional testing confirmed successful job execution with no observed container restarts or out-of-memory terminations.

The configured memory limits represent maximum container allocations rather than measured steady-state memory consumption.

Sustained workload testing and controlled CPU benchmarking remain future improvements.

## Quick Start — Development Mode

### Prerequisites

- Docker Desktop for Windows or macOS, or Docker Engine with the Compose plugin for Linux.
- Git.
- Internet connection for the initial image downloads and build.
- Python 3 (optional, for demonstration and benchmark scripts).

Java, Node.js, PostgreSQL, RabbitMQ and Redis do not need to be installed separately when running the application through Docker.

### 1. Clone the Repository

```bash
git clone https://github.com/404-ehsaas-not-found/TaskForge.git
cd TaskForge
```

### 2. Start the Application

Ensure Docker is running, then execute:

```bash
docker compose up -d --build --scale worker=2
```

Check container status:

```bash
docker compose ps
```

### 3. Access the Dashboard

Open:

**http://localhost:3000**

Wait for the initial build and application startup to finish.

### 4. Create Sample Jobs

Create a job through the dashboard using one of the supported task types.

Alternatively, populate the application with sample jobs:

```bash
python scripts/demo.py
```

On Windows, the following command may be required:

```powershell
py scripts/demo.py
```

On Linux:

```bash
python3 scripts/demo.py
```

### Development Service Endpoints

| Service | Default Local Address |
|---|---|
| Dashboard | http://localhost:3000 |
| REST API | http://localhost:8080/api/jobs |
| Health Endpoint | http://localhost:8080/actuator/health |
| RabbitMQ Management | http://localhost:15672 |

Host ports can be overridden through environment variables,
such as API_PORT and POSTGRES_PORT, to avoid local port conflicts.

Default RabbitMQ development credentials:

- Username: `taskforge`
- Password: `taskforge_dev`

These are non-sensitive development defaults and must not be reused for public deployment.

The dashboard refreshes job state every two seconds.

All published development ports are bound to loopback by default. Development mode is intended for local testing and must not be exposed publicly.

### 5. Stop the Application

```bash
docker compose down
```

Existing persistent job records are retained.

**Warning:** `docker compose down -v` permanently removes the deployment's persistent volumes. Do not use it unless an intentional data reset is required.

See [Windows and Local Development Setup](docs/SETUP.md) for additional configuration and troubleshooting instructions.

## Protected Deployment

TaskForge provides a separate protected deployment configuration using Docker Compose override files.

### Deployment Modes

| Feature | Development | Protected |
|---|---|---|
| Authentication | Disabled | Enabled |
| CSRF Header Enforcement | Disabled | Enabled |
| API Rate Limiting | Disabled | Enabled |
| Infrastructure Host Ports | Loopback-bound | Not Published |
| Credentials | Development Defaults | Custom Credentials |
| Container Memory Limits | Optional | Optional |
| Intended Use | Local Development | Protected Local Operation |

### Configuration Files

| File | Purpose |
|---|---|
| `compose.yaml` | Base application and infrastructure configuration |
| `compose.secure.yaml` | Protected deployment and network isolation |
| `compose.resources.yaml` | Container memory limits |
| `.env.example` | Environment configuration template |
| `.env.secure` | Local protected credentials; not tracked |
| `frontend/nginx.secure.conf` | Gateway authentication, CSRF mitigation and rate limiting |
| `deploy/auth/.htpasswd` | Local bcrypt-hashed gateway credentials; not tracked |

### Start the Protected Deployment

Complete credential and authentication setup using the deployment guide before executing the following command:

```bash
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --build --scale worker=2
```

Access the authenticated dashboard at:

**http://localhost:3000**

Stop the development deployment first if it is already using host port 3000.

### Stop the Protected Deployment

```bash
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml down
```

Development and protected deployments use separate Compose project names and persistent volumes.

For complete credential configuration, authentication setup, worker scaling, monitoring, security verification and troubleshooting instructions, refer to the [TaskForge Deployment Guide](docs/DEPLOYMENT.md).

## Horizontal Worker Scaling

Workers can be scaled independently without changing application source code.

### Development Mode

Run with one worker:

```bash
docker compose up -d --scale worker=1
```

Run with two workers:

```bash
docker compose up -d --scale worker=2
```

Run with four workers:

```bash
docker compose up -d --scale worker=4
```

### Protected Mode

```bash
docker compose -p taskforge-secure --env-file .env.secure -f compose.yaml -f compose.secure.yaml -f compose.resources.yaml up -d --scale worker=4
```

Ensure sufficient system memory is available before increasing the number of worker replicas.

Avoid scaling down during active job execution where possible.

## Testing and Continuous Integration

TaskForge includes automated unit tests, container-backed integration tests, smoke tests, benchmark scripts and GitHub Actions continuous integration.

### Backend Testing

With Docker running:

```bash
cd backend
mvn verify
```

A Java 21 or compatible later JDK and Maven 3.9+ are required for local Maven commands.

A JRE alone is insufficient.

Unit tests can be executed separately:

```bash
mvn test
```

The `mvn verify` command additionally runs Docker-backed integration tests, subject to the configured Testcontainers Docker availability checks.

The optional real-PostgreSQL-only test suite requires an explicit disposable database URL.

See [Validation Documentation](docs/VALIDATION.md) for additional details.

### Frontend Build

From the backend directory:

```bash
cd ../frontend
npm ci
npm run build
cd ..
```

Node.js 22+ is recommended for local frontend builds.

### Smoke Testing

With the development Compose stack running, execute the following from the project root:

```bash
python scripts/smoke_test.py
```

### Performance Testing

Run the benchmark with the current worker configuration:

```bash
python scripts/benchmark.py --jobs 30 --concurrency 6 --duration-ms 100
```

Increase the number of workers:

```bash
docker compose up -d --scale worker=4
```

Repeat the benchmark:

```bash
python scripts/benchmark.py --jobs 30 --concurrency 6 --duration-ms 100
```

To reproduce the recorded scalability workload, use:

```bash
python scripts/benchmark.py --jobs 60 --concurrency 12 --duration-ms 1000
```

Repeat the same workload with one, two and four workers.

Record the worker count, hardware, input parameters and multiple runs before drawing performance conclusions.

These scripts are intended for development mode unless explicitly configured to support protected gateway authentication.

### Continuous Integration

The GitHub Actions workflow is available at:

[TaskForge CI Workflow](.github/workflows/ci.yml)

The workflow provides automated verification of configured build and testing tasks.

Current workflow status is displayed by the CI badge at the top of this README.

## Monitoring and Administration

### Container Status

```bash
docker ps
```

### Resource Consumption

```bash
docker stats --no-stream
```

### Protected API Logs

```bash
docker logs --tail 100 taskforge-secure-api-1
```

### Protected Worker Logs

```bash
docker logs --tail 100 taskforge-secure-worker-1
```

### Gateway Logs

```bash
docker logs --tail 100 taskforge-secure-frontend-1
```

### RabbitMQ Queue Status

```bash
docker exec taskforge-secure-rabbitmq-1 rabbitmqctl list_queues name messages_ready messages_unacknowledged consumers
```

The protected deployment does not expose the RabbitMQ management interface through a host port. Queue administration remains available through Docker commands.

## Repository Structure

```text
TaskForge/
├── backend/
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/
│       ├── main/java/com/taskforge/
│       │   ├── api/
│       │   ├── config/
│       │   ├── domain/
│       │   └── service/
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/
│       └── test/
│
├── frontend/
│   ├── src/
│   ├── package.json
│   ├── package-lock.json
│   ├── nginx.conf
│   ├── nginx.secure.conf
│   └── Dockerfile
│
├── scripts/
│   ├── demo.py
│   ├── smoke_test.py
│   └── benchmark.py
│
├── docs/
│   ├── screenshots/
│   ├── SETUP.md
│   ├── ARCHITECTURE.md
│   ├── API.md
│   ├── DEMO.md
│   ├── INTERVIEW.md
│   ├── GITHUB.md
│   ├── VALIDATION.md
│   └── DEPLOYMENT.md
│
├── .github/
│   └── workflows/
│       └── ci.yml
│
├── .env.example
├── .gitignore
├── compose.yaml
├── compose.secure.yaml
├── compose.resources.yaml
└── README.md
```

Sensitive environment files and locally generated authentication credentials are intentionally excluded from the tracked repository structure.

## Project Documentation

| Document | Description |
|---|---|
| [SETUP.md](docs/SETUP.md) | Windows and Docker Desktop setup, IDE configuration and troubleshooting |
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | State machine, database schema, reliability mechanisms and architectural trade-offs |
| [API.md](docs/API.md) | REST endpoints and example requests |
| [DEMO.md](docs/DEMO.md) | Application demonstration and failure scenarios |
| [INTERVIEW.md](docs/INTERVIEW.md) | Technical explanations, code-reading order and interview questions |
| [GITHUB.md](docs/GITHUB.md) | Repository publishing, continuous integration and hosting considerations |
| [VALIDATION.md](docs/VALIDATION.md) | Verification scope and testing limitations |
| [DEPLOYMENT.md](docs/DEPLOYMENT.md) | Protected deployment, credential management, worker scaling, monitoring and troubleshooting |

## Limitations and Scope

TaskForge is a portfolio-grade distributed job execution platform rather than a production SaaS.

The following limitations are intentionally documented:

- Protected deployment provides gateway-level authentication, CSRF mitigation, API rate limiting and host-port isolation. User-level authorization and multi-tenant isolation are not implemented.

- Public deployment requires HTTPS termination, host firewall configuration and additional infrastructure security measures.

- The platform does not guarantee exactly-once external side effects. Supported task handlers are deterministic and side-effect-free. At-least-once delivery and transactional tokens protect committed job results rather than arbitrary external systems.

- Execution leases are fixed. The task whitelist includes a maximum five-second waiting task. Longer-running jobs would require lease heartbeats and task-specific execution timeouts.

- Priorities apply to queued work and database selection. Running jobs are not preempted, and sustained high-priority traffic may starve lower-priority work.

- Queued-timeout recovery may cause duplicate or stale deliveries under a long backlog.

- PostgreSQL and RabbitMQ are single-instance infrastructure components in the current deployment. Worker redundancy does not provide infrastructure-level high availability.

- Scheduling supports immediate and one-time future execution rather than recurring cron-based schedules.

- Forced cancellation of running jobs is not implemented.

- Job history and terminal failure event queues do not currently have automatic retention policies.

- Local security checks do not constitute a comprehensive security audit or penetration test.

- Cloud deployment has not yet been completed.

- Sustained production workload testing and automated backup and disaster recovery procedures remain future improvements.

Real private or confidential data should not be submitted to the demonstration environment.

## Future Enhancements

- Public cloud deployment with HTTPS.
- User-level authentication and role-based authorization.
- Recurring and cron-based job scheduling.
- Execution lease heartbeats for long-running tasks.
- Distributed tracing and centralized monitoring.
- Automated backup and disaster recovery procedures.
- Webhook-based execution notifications.
- Job history and dead-letter event retention policies.
- Infrastructure-level high availability.
- Extended load testing and performance profiling.

## Author

**Ehsaas Sood**

Integrated M.Tech in Software Engineering  
Vellore Institute of Technology, Vellore

GitHub: [404-ehsaas-not-found](https://github.com/404-ehsaas-not-found)

---

TaskForge was developed as an individual software engineering portfolio project to explore distributed systems, asynchronous job processing, transactional consistency, fault tolerance, horizontal scalability and secure containerized deployment.

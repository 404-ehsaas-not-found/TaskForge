# Architecture and reliability

## 1. Design objectives

TaskForge decouples HTTP submission from execution. Submitting a job is a fast database insert; it does not wait for the task to run. Workers can be scaled independently of the API.

A single Spring Boot codebase creates two runtime roles using environment flags.
- API: JobController + scheduler, no RabbitListener consumer
- Worker: JobWorker, no API controller and no scheduler
- Local IDE mode: all three enabled in one process

The SQL schema is created by Flyway. The code intentionally uses JDBC with explicit SQL instead of an ORM so transaction and locking behaviour can be explained directly.

## 2. Component responsibilities

| Class | Responsibility |
|---|---|
| JobController | Validate HTTP input, expose jobs, logs, counts and transitions |
| JobStore | Persist state; transactional create, dispatch, claim, completion, retry, cancellation and recovery |
| JobScheduler | Poll due work and outbox; repeat bounded batches |
| SchedulerLease | Advisory Redis SET NX + TTL; compare-and-delete release using Lua |
| MessagePublisher | Confirm broker acceptance and detect unroutable messages |
| JobWorker | Parse queue envelopes, atomically claim, run bounded handler, commit result, ack |
| TaskExecutor | Validate and execute known deterministic job types |
| RetryPolicy | Compute exponential backoff |
| RabbitConfig | Declare persistent job classic priority queue and dead-letter queue |
| JsonCodec | Convert between Jackson JSON and database JSONB |

## 3. Data model

```mermaid
erDiagram
  JOBS ||--o{ JOB_LOGS : contains
  JOBS ||--o{ FAILURE_OUTBOX : emits
  JOBS {
    uuid id PK
    varchar name
    varchar type
    jsonb payload
    varchar status
    smallint priority
    int attempts
    int max_attempts
    timestamptz next_run_at
    timestamptz lease_until
    uuid dispatch_token
    uuid execution_token
    varchar idempotency_key UK
    varchar request_hash
    jsonb result
  }
  JOB_LOGS {
    bigint id PK
    uuid job_id FK
    timestamptz created_at
    varchar level
    varchar message
  }
  FAILURE_OUTBOX {
    uuid id PK
    uuid job_id FK
    jsonb payload
    timestamptz published_at
  }
```

Partial indexes target jobs eligible for scheduling, queued timeouts and expired worker leases. Jobs use stable UUIDs. JSONB handles different task payloads while status, attempt and scheduling fields stay queryable columns. The unique idempotency key and request fingerprint protect duplicate HTTP submissions. Request fingerprint treats exact payload object property ordering as part of the request; it is not a canonical JSON semantic-equivalence hash.

## 4. Core sequence

```mermaid
sequenceDiagram
  participant U as Dashboard
  participant A as API
  participant P as PostgreSQL
  participant S as Scheduler
  participant Q as RabbitMQ
  participant W as Worker
  U->>A: POST /api/jobs
  A->>P: INSERT SCHEDULED + log
  P-->>A: Commit
  A-->>U: 201 + job ID
  S->>P: Lock due row FOR UPDATE SKIP LOCKED
  S->>P: Set QUEUED + unique dispatch token (uncommitted)
  S->>Q: Persistent message (ID:token)
  Q-->>S: Publisher confirmation
  S->>P: Commit QUEUED + log
  Q->>W: Deliver message
  W->>P: Lock by ID, conditional claim dispatch token
  W->>P: Commit RUNNING with execution token + lease
  W->>W: Execute bounded task
  W->>P: Conditional commit result using execution token
  W-->>Q: ACK after commit
  U->>A: GET /api/jobs/id and logs
  A-->>U: Updated job
```

A broker may deliver ahead of the scheduler commit. Worker claim acquires a row lock by job ID first, so evaluation sees the committed dispatch state. The message body contains identifiers, not the payload. A worker retrieves trusted typed input from PostgreSQL.

## 5. State invariants

- A claim succeeds only if status is QUEUED and its dispatch token matches. Claim increments attempts, changes status to RUNNING and assigns an execution token.
- Only the matching execution token can commit completion or failure. A late worker after recovery cannot overwrite the newer attempt.
- A cancelled queued job invalidates its dispatch token. Its old broker delivery becomes a harmless no-op.
- The worker acknowledges a delivery only after the transaction commits or the claim proves the delivery is stale. Broker redelivery is expected, not exceptional.
- The scheduler handles overdue queued messages and expired RUNNING attempts. Lease timeout means eligibility for recovery, not a hard execution interrupt.
- A terminal failure and its outbox event are stored in the same transaction. The polling scheduler publishes the event and marks it published after confirm.
- Redis is not the correctness boundary. If its lease expires, or Redis is down, PostgreSQL row locks and tokens still prevent overlapping state transitions.

## 6. Failure table

| Failure | Recovery | Residual limitation |
|---|---|---|
| Request response is lost | Repeat with same idempotency key | Key storage has no TTL |
| Scheduler fails before confirm | Transaction rolls back; next poll retries | Broker might already have accepted message; stale token is ignored |
| Scheduler dies after publish but before commit | DB rolls back, job stays eligible | Broker may hold stale message |
| Worker dies after claim, before commit of result | Unacked delivery requeues; recovery loop eventually expires lease and reschedules | May consume an extra attempt; work may run again |
| Worker dies after result commits, before ACK | Redelivery sees no valid claim | No duplicate committed result |
| Broker loses message despite a queued state | Queue timeout makes job schedulable again | Timeout can also duplicate under backlog |
| Redis unavailable | Database locking fallback | More scheduler contention |
| PostgreSQL unavailable | APIs return failures, worker NACKs and retries; wait for recovery | No independent durable state service |
| Final failure outbox publish fails | Retry unpublished event | Duplicate DLQ event possible if broker confirms then DB transaction fails; eventId deduplicates consumers |
| Malformed broker message | RabbitMQ rejects without requeue, routes to dead queue | No associated valid job record |

## 7. Queue priority and scalability

The database polls due rows sorted by priority DESC, next_run_at, created_at. With multiple schedulers, `FOR UPDATE SKIP LOCKED` skips rows locked by others. RabbitMQ classic queue priority 0–9 applies to waiting messages. Prefetch is one per consumer to keep higher-priority jobs eligible, but a running job cannot be preempted. There is no fairness or aging guarantee. The scheduler processes up to 20 dispatches, recoveries and outbox events per poll; publisher confirm is synchronous and limits dispatch throughput.

Redis uses a short, unique-token lease to reduce concurrent polling, not to prove mutual exclusion over job execution. Compare-and-delete release avoids deleting a successor's lease. The lease may expire during longer polling batches; DB constraints remain authoritative.

## 8. Why not claim exactly once?

Reliable messaging commonly provides at-least-once delivery. Updating PostgreSQL and publishing to RabbitMQ are independent systems; there is no distributed transaction. TaskForge uses publisher confirms, transactional state changes, unique dispatch tokens, bounded attempts and a recovery loop to make delivery recoverable. Its deterministic handlers avoid external irreversible effects. An email sender or payment task would require provider-specific idempotency keys or a transactional outbox with deduplication at the consumer. Do not claim exactly-once execution or production high availability.

The scheduler holds a database lock during the bounded publish/confirm interval for clarity. High-throughput production systems may use a dedicated dispatch outbox, batching publisher confirms, partitioning and independent relays.

## 9. Security and production considerations

This prototype is intentionally single-user and loopback-only. PostgreSQL/Rabbit/Redis are local infrastructure. Do not store secrets in job payloads; results/history are persisted and visible. Before public deployment add authentication, authorisation/RBAC, TLS, secret management, request and rate limits, tenancy if required, encrypted backups, data retention, resource isolation and security review. The broker is a single durable classic queue, not a replicated quorum queue. Increasing replicas alone does not create full high availability.

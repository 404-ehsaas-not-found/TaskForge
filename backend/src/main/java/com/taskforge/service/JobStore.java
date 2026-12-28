package com.taskforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.config.RabbitConfig;
import com.taskforge.domain.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.sql.*;
import java.time.Instant;
import java.util.*;

@Service
public class JobStore {
    private final JdbcTemplate db;
    private final JsonCodec json;
    private final TaskExecutor tasks;
    private final MessagePublisher publisher;
    private final int leaseSeconds;
    private final int queueTimeoutSeconds;
    private final RowMapper<Job> jobMapper;

    public JobStore(JdbcTemplate db, JsonCodec json, TaskExecutor tasks, MessagePublisher publisher,
                    @Value("${taskforge.lease-seconds}") int leaseSeconds,
                    @Value("${taskforge.queue-timeout-seconds}") int queueTimeoutSeconds) {
        this.db = db; this.json = json; this.tasks = tasks; this.publisher = publisher;
        if (leaseSeconds < 10 || queueTimeoutSeconds < 10)
            throw new IllegalArgumentException("Queue and execution timeouts must be at least 10 seconds");
        this.leaseSeconds = leaseSeconds; this.queueTimeoutSeconds = queueTimeoutSeconds;
        this.jobMapper = (rs, n) -> new Job(
                rs.getObject("id", UUID.class), rs.getString("name"), JobType.valueOf(rs.getString("type")),
                json.read(rs.getString("payload")), rs.getInt("priority"), JobStatus.valueOf(rs.getString("status")),
                rs.getInt("max_attempts"), rs.getInt("attempts"), time(rs, "created_at"), time(rs, "updated_at"),
                time(rs, "next_run_at"), time(rs, "queued_at"), time(rs, "started_at"), time(rs, "finished_at"),
                rs.getString("worker_id"), json.read(rs.getString("result")), rs.getString("error"));
    }

    private static Instant time(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
    private static Timestamp ts(Instant instant) { return Timestamp.from(instant); }
    private Optional<Job> first(List<Job> jobs) { return jobs.stream().findFirst(); }
    private ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found"); }
    private ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    private void log(UUID id, String level, String message) {
        db.update("INSERT INTO job_logs(job_id, level, message) VALUES (?, ?, ?)", id, level, message);
    }
    private Job locked(UUID id) {
        return first(db.query("SELECT * FROM jobs WHERE id = ? FOR UPDATE", jobMapper, id)).orElseThrow(this::notFound);
    }

    @Transactional
    public Job create(CreateJob request, String idempotencyKey) {
        tasks.validate(request.type(), request.payload());
        if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > 120))
            throw new IllegalArgumentException("Idempotency-Key must be 1–120 characters");
        Map<String, Object> fingerprint = new LinkedHashMap<>();
        fingerprint.put("name", request.name().trim());
        fingerprint.put("type", request.type());
        fingerprint.put("payload", request.payload());
        fingerprint.put("priority", request.effectivePriority());
        fingerprint.put("maxAttempts", request.effectiveMaxAttempts());
        fingerprint.put("runAt", request.runAt());
        String hash = Digests.sha256(json.write(fingerprint));
        Instant now = Instant.now();
        Instant due = request.runAt() == null || request.runAt().isBefore(now) ? now : request.runAt();
        if (due.isAfter(now.plusSeconds(366L * 24 * 3600)))
            throw new IllegalArgumentException("Jobs may be scheduled up to one year ahead");
        UUID id = UUID.randomUUID();
        int inserted = db.update("""
                INSERT INTO jobs(id,name,type,payload,priority,status,max_attempts,created_at,updated_at,
                                 next_run_at,idempotency_key,request_hash)
                VALUES (?,?,?,CAST(? AS jsonb),?,'SCHEDULED',?,?,?,?,?,?)
                ON CONFLICT (idempotency_key) DO NOTHING
                """, id, request.name().trim(), request.type().name(), json.write(request.payload()),
                request.effectivePriority(), request.effectiveMaxAttempts(), ts(now), ts(now), ts(due), idempotencyKey, hash);
        if (inserted == 0) {
            var existing = db.queryForMap("SELECT id, request_hash FROM jobs WHERE idempotency_key=?", idempotencyKey);
            if (!hash.equals(existing.get("request_hash"))) throw conflict("Idempotency key already used for a different request");
            return get((UUID) existing.get("id"));
        }
        log(id, "INFO", "Job created; eligible at " + due);
        return get(id);
    }

    public Job get(UUID id) {
        return first(db.query("SELECT * FROM jobs WHERE id=?", jobMapper, id)).orElseThrow(this::notFound);
    }

    public JobPage list(JobStatus status, JobType type, String search, int page, int size) {
        if (page < 0 || page > 10000 || size < 1 || size > 100) throw new IllegalArgumentException("Invalid pagination");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null) { where.append(" AND status=?"); args.add(status.name()); }
        if (type != null) { where.append(" AND type=?"); args.add(type.name()); }
        if (search != null && !search.isBlank()) {
            if (search.length() > 120) throw new IllegalArgumentException("Search too long");
            where.append(" AND (position(lower(?) in lower(name)) > 0 OR position(lower(?) in CAST(id AS text)) > 0)");
            args.add(search.trim()); args.add(search.trim());
        }
        long total = Objects.requireNonNull(db.queryForObject("SELECT count(*) FROM jobs" + where, Long.class, args.toArray()));
        args.add(size); args.add((long) page * size);
        List<Job> items = db.query("SELECT * FROM jobs" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?", jobMapper, args.toArray());
        return new JobPage(items, total, page, size);
    }

    public List<JobLog> logs(UUID id) {
        get(id);
        return db.query("SELECT id,created_at,level,message FROM job_logs WHERE job_id=? ORDER BY id DESC LIMIT 200",
                (rs,n) -> new JobLog(rs.getLong("id"), time(rs,"created_at"), rs.getString("level"), rs.getString("message")), id);
    }

    public Map<String, Long> stats() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (JobStatus status : JobStatus.values()) result.put(status.name(), 0L);
        db.query("SELECT status, count(*) AS n FROM jobs GROUP BY status",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getString("status"), rs.getLong("n")));
        result.put("TOTAL", result.values().stream().mapToLong(Long::longValue).sum());
        return result;
    }

    @Transactional
    public Job cancel(UUID id) {
        Job j = locked(id);
        if (j.status() != JobStatus.SCHEDULED && j.status() != JobStatus.QUEUED && j.status() != JobStatus.RETRY_WAIT)
            throw conflict("Only scheduled, queued or retrying jobs can be cancelled");
        db.update("""
            UPDATE jobs SET status='CANCELLED', updated_at=now(), finished_at=now(),
                            dispatch_token=NULL, execution_token=NULL, lease_until=NULL WHERE id=?
            """, id);
        log(id, "INFO", "Job cancelled");
        return get(id);
    }

    @Transactional
    public Job retry(UUID id) {
        Job j = locked(id);
        if (j.status() != JobStatus.FAILED && j.status() != JobStatus.CANCELLED)
            throw conflict("Only failed or cancelled jobs can be retried manually");
        db.update("""
            UPDATE jobs SET status='SCHEDULED', attempts=0, next_run_at=now(), updated_at=now(),
                            queued_at=NULL, started_at=NULL, finished_at=NULL, lease_until=NULL,
                            dispatch_token=NULL, execution_token=NULL, worker_id=NULL, result=NULL, error=NULL
            WHERE id=?
            """, id);
        log(id, "INFO", "Manual retry requested; attempt counter reset");
        return get(id);
    }

    /** Lock a single due job, publish with broker confirmation, then commit QUEUED.
     * A worker claiming the same row waits for this transaction to commit.
     * A crash between publish and commit can cause redelivery; dispatch tokens fence it.
     */
    @Transactional
    public boolean dispatchOne() {
        Optional<Job> due = first(db.query("""
                SELECT * FROM jobs WHERE status IN ('SCHEDULED','RETRY_WAIT') AND next_run_at <= now()
                ORDER BY priority DESC, next_run_at, created_at LIMIT 1 FOR UPDATE SKIP LOCKED
                """, jobMapper));
        if (due.isEmpty()) return false;
        Job j = due.get();
        UUID token = UUID.randomUUID();
        db.update("""
            UPDATE jobs SET status='QUEUED', dispatch_token=?, queued_at=now(), updated_at=now()
            WHERE id=?
            """, token, j.id());
        publisher.publish(RabbitConfig.JOB_QUEUE, j.id() + ":" + token, j.priority());
        log(j.id(), "INFO", "Dispatched to message queue (priority " + j.priority() + ")");
        return true;
    }

    @Transactional
    public Optional<WorkItem> claim(UUID id, UUID dispatchToken, String workerId) {
        // Lock by ID first, even if the currently visible status is still SCHEDULED.
        // This waits for a concurrent publish transaction before evaluating its new dispatch token.
        if (db.queryForList("SELECT id FROM jobs WHERE id=? FOR UPDATE", UUID.class, id).isEmpty())
            return Optional.empty();
        UUID executionToken = UUID.randomUUID();
        var updated = db.query("""
            UPDATE jobs SET status='RUNNING', attempts=attempts+1, worker_id=?, execution_token=?,
                started_at=now(), updated_at=now(), lease_until=now() + (? * interval '1 second')
            WHERE id=? AND status='QUEUED' AND dispatch_token=? AND attempts < max_attempts
            RETURNING *
            """, jobMapper, workerId, executionToken, leaseSeconds, id, dispatchToken);
        if (updated.isEmpty()) return Optional.empty();
        Job j = updated.getFirst();
        log(id, "INFO", "Attempt " + j.attempts() + "/" + j.maxAttempts() + " started on " + workerId);
        return Optional.of(new WorkItem(j, executionToken));
    }

    @Transactional
    public boolean succeed(WorkItem item, JsonNode result) {
        UUID id = item.job().id();
        int updated = db.update("""
            UPDATE jobs SET status='SUCCEEDED', result=CAST(? AS jsonb), error=NULL, finished_at=now(),
                updated_at=now(), lease_until=NULL, execution_token=NULL, dispatch_token=NULL
            WHERE id=? AND status='RUNNING' AND execution_token=?
            """, json.write(result), id, item.executionToken());
        if (updated == 1) log(id, "INFO", "Job completed successfully");
        return updated == 1;
    }

    @Transactional
    public boolean fail(WorkItem item, String error) {
        UUID id = item.job().id();
        var rows = db.query("""
            SELECT * FROM jobs WHERE id=? AND status='RUNNING' AND execution_token=? FOR UPDATE
            """, jobMapper, id, item.executionToken());
        if (rows.isEmpty()) return false;
        transitionFailure(rows.getFirst(), error);
        return true;
    }

    private void transitionFailure(Job j, String error) {
        String safeError = error == null ? "Task failed" : error.substring(0, Math.min(error.length(), 1000));
        if (j.attempts() < j.maxAttempts()) {
            long seconds = RetryPolicy.delaySeconds(j.attempts());
            db.update("""
                UPDATE jobs SET status='RETRY_WAIT', error=?, next_run_at=now()+(?*interval '1 second'),
                    updated_at=now(), lease_until=NULL, execution_token=NULL, dispatch_token=NULL
                WHERE id=?
                """, safeError, seconds, j.id());
            log(j.id(), "WARN", "Attempt failed: " + safeError.substring(0, Math.min(800, safeError.length())) + "; retry in " + seconds + "s");
        } else {
            db.update("""
                UPDATE jobs SET status='FAILED', error=?, finished_at=now(), updated_at=now(),
                    lease_until=NULL, execution_token=NULL, dispatch_token=NULL WHERE id=?
                """, safeError, j.id());
            UUID eventId = UUID.randomUUID();
            String event = json.write(Map.of("eventId", eventId, "jobId", j.id(), "attempts", j.attempts(),
                    "error", safeError, "failedAt", Instant.now()));
            db.update("INSERT INTO failure_outbox(id, job_id, payload) VALUES (?,?,CAST(? AS jsonb))", eventId, j.id(), event);
            log(j.id(), "ERROR", "Attempts exhausted; failure event scheduled for dead-letter queue");
        }
    }

    @Transactional
    public boolean recoverOne() {
        var expired = first(db.query("""
            SELECT * FROM jobs WHERE status='RUNNING' AND lease_until < now()
            ORDER BY lease_until LIMIT 1 FOR UPDATE SKIP LOCKED
            """, jobMapper));
        if (expired.isPresent()) {
            transitionFailure(expired.get(), "Worker execution lease expired");
            return true;
        }
        var old = first(db.query("""
            SELECT * FROM jobs WHERE status='QUEUED' AND queued_at < now() - (? * interval '1 second')
            ORDER BY queued_at LIMIT 1 FOR UPDATE SKIP LOCKED
            """, jobMapper, queueTimeoutSeconds));
        if (old.isEmpty()) return false;
        db.update("""
            UPDATE jobs SET status='SCHEDULED', next_run_at=now(), updated_at=now(),
                            dispatch_token=NULL, queued_at=NULL WHERE id=?
            """, old.get().id());
        log(old.get().id(), "WARN", "Queue delivery timed out; job will be dispatched again");
        return true;
    }

    @Transactional
    public boolean publishFailureOne() {
        var events = db.queryForList("""
            SELECT id, payload::text AS payload FROM failure_outbox WHERE published_at IS NULL
            ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED
            """);
        if (events.isEmpty()) return false;
        var event = events.getFirst();
        publisher.publish(RabbitConfig.DEAD_QUEUE, (String) event.get("payload"), 0);
        db.update("UPDATE failure_outbox SET published_at=now() WHERE id=?", event.get("id"));
        return true;
    }
}

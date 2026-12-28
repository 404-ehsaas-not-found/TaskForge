package com.taskforge.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

public record Job(
        UUID id, String name, JobType type, JsonNode payload, int priority, JobStatus status,
        int maxAttempts, int attempts, Instant createdAt, Instant updatedAt, Instant nextRunAt,
        Instant queuedAt, Instant startedAt, Instant finishedAt, String workerId,
        JsonNode result, String error
) {}

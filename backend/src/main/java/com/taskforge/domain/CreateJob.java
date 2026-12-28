package com.taskforge.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.Instant;

public record CreateJob(
        @NotBlank @Size(max = 120) String name,
        @NotNull JobType type,
        @NotNull JsonNode payload,
        @Min(0) @Max(9) Integer priority,
        @Min(1) @Max(5) Integer maxAttempts,
        Instant runAt
) {
    public int effectivePriority() { return priority == null ? 5 : priority; }
    public int effectiveMaxAttempts() { return maxAttempts == null ? 3 : maxAttempts; }
}

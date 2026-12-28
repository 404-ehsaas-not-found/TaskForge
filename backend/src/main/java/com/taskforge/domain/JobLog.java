package com.taskforge.domain;

import java.time.Instant;

public record JobLog(long id, Instant createdAt, String level, String message) {}

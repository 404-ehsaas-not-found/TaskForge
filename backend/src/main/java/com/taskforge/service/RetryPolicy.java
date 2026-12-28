package com.taskforge.service;

public final class RetryPolicy {
    private RetryPolicy() {}
    // Attempts are 1-based; initial retry after 2 seconds, then 4, 8, 16.
    public static long delaySeconds(int attempts) {
        return Math.min(60, 1L << Math.min(6, Math.max(1, attempts)));
    }
}

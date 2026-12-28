package com.taskforge.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetryPolicyTest {
    @Test void exponentialBackoffIsCapped() {
        assertEquals(2,RetryPolicy.delaySeconds(1));
        assertEquals(4,RetryPolicy.delaySeconds(2));
        assertEquals(8,RetryPolicy.delaySeconds(3));
        assertEquals(16,RetryPolicy.delaySeconds(4));
        assertEquals(60,RetryPolicy.delaySeconds(99));
    }
}

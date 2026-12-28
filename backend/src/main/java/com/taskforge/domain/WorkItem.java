package com.taskforge.domain;

import java.util.UUID;

public record WorkItem(Job job, UUID executionToken) {}

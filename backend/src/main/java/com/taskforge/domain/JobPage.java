package com.taskforge.domain;

import java.util.List;

public record JobPage(List<Job> items, long total, int page, int size) {}

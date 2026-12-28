package com.taskforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskforge.domain.Job;
import com.taskforge.domain.JobType;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class TaskExecutor {
    private static final Pattern WORD = Pattern.compile("\\S+");
    private final JsonCodec json;
    public TaskExecutor(JsonCodec json) { this.json = json; }

    public void validate(JobType type, JsonNode payload) {
        if (payload == null || !payload.isObject()) throw new IllegalArgumentException("Payload must be a JSON object");
        if (json.write(payload).length() > 16_000) throw new IllegalArgumentException("Payload exceeds 16,000 characters");
        switch (type) {
            case WORD_COUNT, CHECKSUM -> {
                if (!payload.path("text").isTextual()) throw new IllegalArgumentException("Payload requires a text string");
            }
            case REPORT -> {
                JsonNode values = payload.path("values");
                if (!values.isArray() || values.isEmpty() || values.size() > 1000)
                    throw new IllegalArgumentException("Provide 1–1000 numeric values");
                for (JsonNode n : values) {
                    if (!n.isNumber() || !Double.isFinite(n.asDouble()) || Math.abs(n.asDouble()) > 1e12)
                        throw new IllegalArgumentException("All values must be finite numbers within ±1e12");
                }
            }
            case WAIT -> {
                var millis = payload.path("milliseconds");
                if (!millis.isIntegralNumber() || !millis.canConvertToInt() || millis.asInt() < 0 || millis.asInt() > 5000)
                    throw new IllegalArgumentException("milliseconds must be an integer from 0 to 5000");
            }
            case FAIL_ONCE, FAIL_ALWAYS -> { /* Explicit demo tasks; no external side effects. */ }
        }
    }

    public JsonNode execute(Job job) throws InterruptedException, TaskFailure {
        JsonNode p = job.payload();
        return switch (job.type()) {
            case WORD_COUNT -> {
                String text = p.path("text").asText();
                long words = WORD.matcher(text).results().count();
                yield json.tree(Map.of("words", words, "characters", text.codePointCount(0, text.length())));
            }
            case CHECKSUM -> json.tree(Map.of("algorithm", "SHA-256", "checksum", Digests.sha256(p.path("text").asText())));
            case REPORT -> {
                DoubleSummaryStatistics stats = new DoubleSummaryStatistics();
                p.path("values").forEach(n -> stats.accept(n.asDouble()));
                yield json.tree(Map.of("count", stats.getCount(), "sum", stats.getSum(), "min", stats.getMin(),
                        "max", stats.getMax(), "mean", stats.getAverage()));
            }
            case WAIT -> {
                int ms = p.path("milliseconds").asInt();
                Thread.sleep(ms);
                yield json.tree(Map.of("waitedMilliseconds", ms));
            }
            case FAIL_ONCE -> {
                if (job.attempts() == 1) throw new TaskFailure("Simulated transient failure (first attempt)");
                yield json.tree(Map.of("message", "Recovered on attempt " + job.attempts()));
            }
            case FAIL_ALWAYS -> throw new TaskFailure("Simulated permanent failure");
        };
    }

    public static class TaskFailure extends Exception {
        public TaskFailure(String message) { super(message); }
    }
}

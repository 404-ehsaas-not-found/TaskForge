package com.taskforge.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.domain.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class TaskExecutorTest {
    private final JsonCodec json = new JsonCodec(new ObjectMapper());
    private final TaskExecutor executor = new TaskExecutor(json);
    private Job job(JobType type, Object payload, int attempt) {
        return new Job(UUID.randomUUID(), "test", type, json.tree(payload), 5, JobStatus.RUNNING, 3, attempt,
                Instant.now(), Instant.now(), Instant.now(), null, Instant.now(), null, "test-worker", null, null);
    }
    @Test void countsWhitespaceSeparatedWords() throws Exception {
        var result = executor.execute(job(JobType.WORD_COUNT, Map.of("text", "one  two\nthree"),1));
        assertEquals(3,result.path("words").asInt());
        assertEquals(14,result.path("characters").asInt());
    }
    @Test void blankTextHasZeroWords() throws Exception {
        assertEquals(0, executor.execute(job(JobType.WORD_COUNT, Map.of("text","  "),1)).path("words").asInt());
    }
    @Test void checksumMatchesKnownDigest() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                executor.execute(job(JobType.CHECKSUM,Map.of("text","abc"),1)).path("checksum").asText());
    }
    @Test void reportComputesSummary() throws Exception {
        var result = executor.execute(job(JobType.REPORT,Map.of("values",new int[]{1,2,6}),1));
        assertEquals(3,result.path("count").asInt());
        assertEquals(9,result.path("sum").asDouble());
        assertEquals(3,result.path("mean").asDouble());
        assertEquals(1,result.path("min").asDouble());
        assertEquals(6,result.path("max").asDouble());
    }
    @Test void transientFailureRecovers() throws Exception {
        assertThrows(TaskExecutor.TaskFailure.class,()->executor.execute(job(JobType.FAIL_ONCE,Map.of(),1)));
        assertTrue(executor.execute(job(JobType.FAIL_ONCE,Map.of(),2)).path("message").asText().contains("2"));
    }
    @Test void permanentFailureThrows() {
        assertThrows(TaskExecutor.TaskFailure.class,()->executor.execute(job(JobType.FAIL_ALWAYS,Map.of(),2)));
    }
    @Test void waitIsBoundedAndValidated() throws Exception {
        executor.validate(JobType.WAIT,json.tree(Map.of("milliseconds",0)));
        assertEquals(0,executor.execute(job(JobType.WAIT,Map.of("milliseconds",0),1)).path("waitedMilliseconds").asInt());
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.WAIT,json.tree(Map.of("milliseconds",99999))));
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.WAIT,json.tree(Map.of("milliseconds",1.5))));
    }
    @Test void invalidPayloadRejected() {
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.WORD_COUNT,json.tree(Map.of())));
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.REPORT,json.tree(Map.of("values",new String[]{"a"}))));
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.REPORT,json.tree(Map.of("values",new int[]{}))));
        assertThrows(IllegalArgumentException.class,()->executor.validate(JobType.CHECKSUM,json.tree("abc")));
    }
}

package com.taskforge.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.config.RabbitConfig;
import com.taskforge.domain.*;
import com.taskforge.service.JobStore;
import com.taskforge.service.MessagePublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Optional database-only integration suite. Uses real PostgreSQL and Flyway with a mocked broker.
 * Set TASKFORGE_TEST_DB_URL to a disposable PostgreSQL database. Only the isolated
 * taskforge_sql_test schema is cleared; never point tests at a production database.
 */
@EnabledIfEnvironmentVariable(named="TASKFORGE_TEST_DB_URL", matches="jdbc:postgresql:.*")
@AutoConfigureMockMvc
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK, properties={
        "spring.datasource.url=${TASKFORGE_TEST_DB_URL}",
        "spring.datasource.username=${TASKFORGE_TEST_DB_USER:taskforge}",
        "spring.datasource.password=${TASKFORGE_TEST_DB_PASSWORD:taskforge_dev}",
        "spring.datasource.hikari.schema=taskforge_sql_test",
        "spring.flyway.schemas=taskforge_sql_test",
        "spring.flyway.default-schema=taskforge_sql_test",
        "spring.rabbitmq.dynamic=false",
        "taskforge.api-enabled=true",
        "taskforge.scheduler-enabled=false",
        "taskforge.worker-enabled=false"
})
class JobStoreExternalIT {
    @Autowired JobStore store;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;
    @MockitoBean MessagePublisher publisher;

    @BeforeEach void clean() {
        db.update("TRUNCATE taskforge_sql_test.failure_outbox, taskforge_sql_test.job_logs, taskforge_sql_test.jobs RESTART IDENTITY");
    }

    private CreateJob request(JobType type, Map<String,?> payload, int attempts, Instant due) {
        return new CreateJob("sql-test",type,mapper.valueToTree(payload),5,attempts,due);
    }

    private UUID dispatchToken() {
        ArgumentCaptor<String> message=ArgumentCaptor.forClass(String.class);
        verify(publisher).publish(eq(RabbitConfig.JOB_QUEUE),message.capture(),eq(5));
        return UUID.fromString(message.getValue().split(":")[1]);
    }

    @Test void realDatabaseClaimAndTokenFencing() {
        var j=store.create(request(JobType.WORD_COUNT,Map.of("text","hi there"),3,null),null);
        assertTrue(store.dispatchOne());
        UUID token=dispatchToken();
        assertEquals(JobStatus.QUEUED,store.get(j.id()).status());
        assertTrue(store.claim(j.id(),UUID.randomUUID(),"untrusted").isEmpty());
        var item=store.claim(j.id(),token,"worker-1").orElseThrow();
        assertTrue(store.claim(j.id(),token,"worker-2").isEmpty());
        assertEquals(1,item.job().attempts());
        assertTrue(store.succeed(item,mapper.valueToTree(Map.of("words",2))));
        assertFalse(store.succeed(item,mapper.valueToTree(Map.of("words",3))));
        assertEquals(2,store.get(j.id()).result().path("words").asInt());
        assertEquals(1,store.stats().get("SUCCEEDED"));
    }

    @Test void brokerFailureRollsBackDispatch() {
        var j=store.create(request(JobType.CHECKSUM,Map.of("text","test"),3,null),null);
        doThrow(new IllegalStateException("broker offline")).when(publisher).publish(eq(RabbitConfig.JOB_QUEUE),anyString(),eq(5));
        assertThrows(IllegalStateException.class,store::dispatchOne);
        assertEquals(JobStatus.SCHEDULED,store.get(j.id()).status());
        assertEquals(0,store.get(j.id()).attempts());
    }

    @Test void expiredLeaseAndTerminalFailureOutbox() {
        var j=store.create(request(JobType.FAIL_ALWAYS,Map.of(),1,null),null);
        assertTrue(store.dispatchOne());
        var item=store.claim(j.id(),dispatchToken(),"worker").orElseThrow();
        db.update("UPDATE jobs SET lease_until=now()-interval '1 second' WHERE id=?",j.id());
        assertTrue(store.recoverOne());
        assertEquals(JobStatus.FAILED,store.get(j.id()).status());
        assertFalse(store.succeed(item,mapper.valueToTree(Map.of("stale",true))));
        assertTrue(store.publishFailureOne());
        verify(publisher).publish(eq(RabbitConfig.DEAD_QUEUE),contains(j.id().toString()),eq(0));
        assertTrue(Boolean.TRUE.equals(db.queryForObject("SELECT published_at IS NOT NULL FROM failure_outbox WHERE job_id=?",Boolean.class,j.id())));
    }

    @Test void workerWaitsForDispatchTransactionBeforeClaiming() throws Exception {
        var j=store.create(request(JobType.WORD_COUNT,Map.of("text","hi"),3,null),null);
        CountDownLatch publishing=new CountDownLatch(1), release=new CountDownLatch(1);
        AtomicReference<UUID> token=new AtomicReference<>();
        doAnswer(invocation->{
            String msg=invocation.getArgument(1);
            token.set(UUID.fromString(msg.split(":")[1]));
            publishing.countDown();
            if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("test latch timed out");
            return null;
        }).when(publisher).publish(eq(RabbitConfig.JOB_QUEUE),anyString(),eq(5));
        try(ExecutorService pool=Executors.newFixedThreadPool(2)) {
            Future<Boolean> dispatch=pool.submit(store::dispatchOne);
            try {
                assertTrue(publishing.await(5,TimeUnit.SECONDS));
                CountDownLatch started=new CountDownLatch(1);
                Future<java.util.Optional<WorkItem>> claim=pool.submit(()->{
                    started.countDown();
                    return store.claim(j.id(),token.get(),"worker");
                });
                assertTrue(started.await(2,TimeUnit.SECONDS));
                assertThrows(TimeoutException.class,()->claim.get(250,TimeUnit.MILLISECONDS));
                release.countDown();
                assertTrue(dispatch.get(5,TimeUnit.SECONDS));
                assertTrue(claim.get(5,TimeUnit.SECONDS).isPresent());
            } finally { release.countDown(); }
        }
    }

    @Test void httpApiValidationAndIdempotentSubmission() throws Exception {
        var req=request(JobType.REPORT,Map.of("values",new int[]{1,2}),2,Instant.now().plusSeconds(120));
        String body=mapper.writeValueAsString(req);
        var response=mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key","mvc-test").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();
        String id=mapper.readTree(response.getResponse().getContentAsString()).path("id").asText();
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key","mvc-test").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        mvc.perform(get("/api/jobs").param("status","SCHEDULED")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/jobs/"+id+"/logs")).andExpect(status().isOk()).andExpect(jsonPath("$[0].level").value("INFO"));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Invalid\",\"type\":\"WAIT\",\"payload\":{\"milliseconds\":-1}}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/jobs/"+id+"/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test void futureJobCannotDispatchAndCancellationRetryWorks() {
        var req=request(JobType.REPORT,Map.of("values",new int[]{1,2}),2,Instant.now().plusSeconds(120));
        var j=store.create(req,"idempotency-test");
        assertEquals(j.id(),store.create(req,"idempotency-test").id());
        assertFalse(store.dispatchOne());
        assertEquals(1,store.list(JobStatus.SCHEDULED,JobType.REPORT,"SQL-test",0,12).total());
        assertEquals(JobStatus.CANCELLED,store.cancel(j.id()).status());
        assertEquals(JobStatus.SCHEDULED,store.retry(j.id()).status());
        assertTrue(store.dispatchOne());
        assertEquals(JobStatus.QUEUED,store.get(j.id()).status());
    }
}

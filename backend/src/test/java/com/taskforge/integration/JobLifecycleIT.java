package com.taskforge.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskforge.config.RabbitConfig;
import com.taskforge.domain.*;
import com.taskforge.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import java.time.*;
import java.util.Map;
import java.util.UUID;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "taskforge.poll-ms=150", "taskforge.lease-seconds=10", "taskforge.queue-timeout-seconds=20"
})
class JobLifecycleIT {
    @Container static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container static RabbitMQContainer rabbit = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4.1-management-alpine"))
            .withAdminUser("taskforge").withAdminPassword("taskforge_dev");
    @Container static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
    @DynamicPropertySource static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",postgres::getJdbcUrl);
        r.add("spring.datasource.username",postgres::getUsername);
        r.add("spring.datasource.password",postgres::getPassword);
        r.add("spring.rabbitmq.host",rabbit::getHost);
        r.add("spring.rabbitmq.port",rabbit::getAmqpPort);
        r.add("spring.rabbitmq.username",rabbit::getAdminUsername);
        r.add("spring.rabbitmq.password",rabbit::getAdminPassword);
        r.add("spring.data.redis.host",redis::getHost);
        r.add("spring.data.redis.port",()->redis.getMappedPort(6379));
    }
    @Autowired JobStore store;
    @Autowired ObjectMapper mapper;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired JdbcTemplate db;
    @Autowired MessagePublisher publisher;

    CreateJob request(JobType type, Map<String,?> payload, int attempts, Instant due) {
        return new CreateJob("integration-"+UUID.randomUUID(),type,mapper.valueToTree(payload),5,attempts,due);
    }
    Job waitFor(UUID id, JobStatus state) {
        await().atMost(Duration.ofSeconds(25)).until(()->store.get(id).status()==state);
        return store.get(id);
    }
    @Test void jobRunsAndResultIsPersisted() {
        Job j=store.create(request(JobType.WORD_COUNT,Map.of("text","one two three"),2,null),null);
        Job done=waitFor(j.id(),JobStatus.SUCCEEDED);
        assertEquals(3,done.result().path("words").asInt());
        assertEquals(1,done.attempts());
        assertTrue(store.logs(j.id()).stream().anyMatch(l->l.message().contains("completed")));
    }
    @Test void failureRetriesAndSucceeds() {
        Job j=store.create(request(JobType.FAIL_ONCE,Map.of(),3,null),null);
        assertEquals(2,waitFor(j.id(),JobStatus.SUCCEEDED).attempts());
    }
    @Test void terminalFailurePublishesOutboxEvent() {
        Job j=store.create(request(JobType.FAIL_ALWAYS,Map.of(),1,null),null);
        waitFor(j.id(),JobStatus.FAILED);
        await().atMost(Duration.ofSeconds(15)).until(()->Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM failure_outbox WHERE job_id=? AND published_at IS NOT NULL)",Boolean.class,j.id())));
        // Confirm that the failure event was actually routed to the durable dead queue.
        await().atMost(Duration.ofSeconds(10)).until(()->{
            var m=rabbitTemplate.receive(RabbitConfig.DEAD_QUEUE,200);
            return m!=null && new String(m.getBody(),java.nio.charset.StandardCharsets.UTF_8).contains(j.id().toString());
        });
    }
    @Test void scheduledJobAndIdempotencyAndCancellation() {
        var req=request(JobType.CHECKSUM,Map.of("text","abc"),2,Instant.now().plusSeconds(60));
        String key=UUID.randomUUID().toString();
        Job first=store.create(req,key);
        assertEquals(first.id(),store.create(req,key).id());
        assertThrows(ResponseStatusException.class,()->store.create(request(JobType.CHECKSUM,Map.of("text","other"),2,null),key));
        assertEquals(JobStatus.SCHEDULED,store.get(first.id()).status());
        assertEquals(JobStatus.CANCELLED,store.cancel(first.id()).status());
        assertEquals(JobStatus.SCHEDULED,store.retry(first.id()).status());
        waitFor(first.id(),JobStatus.SUCCEEDED);
    }
    @Test void staleDeliveryCannotRunCompletedJobAgain() {
        Job j=store.create(request(JobType.CHECKSUM,Map.of("text","hello"),2,null),null);
        waitFor(j.id(),JobStatus.SUCCEEDED);
        publisher.publish(RabbitConfig.JOB_QUEUE,j.id()+":"+UUID.randomUUID(),9);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(()->store.get(j.id()).attempts()==1);
        assertEquals(JobStatus.SUCCEEDED,store.get(j.id()).status());
    }
    @Test void expiredWorkerLeaseIsRecovered() {
        Job j=store.create(request(JobType.CHECKSUM,Map.of("text","recover"),3,Instant.now().plusSeconds(120)),null);
        db.update("UPDATE jobs SET status='RUNNING', attempts=1, execution_token=?, lease_until=now()-interval '1 second' WHERE id=?",
                UUID.randomUUID(),j.id());
        assertEquals(2,waitFor(j.id(),JobStatus.SUCCEEDED).attempts());
    }
}

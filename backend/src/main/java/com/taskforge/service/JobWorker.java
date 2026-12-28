package com.taskforge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.rabbitmq.client.Channel;
import com.taskforge.config.RabbitConfig;
import com.taskforge.domain.WorkItem;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name="taskforge.worker-enabled", havingValue="true", matchIfMissing=true)
public class JobWorker {
    private static final Logger LOG = LoggerFactory.getLogger(JobWorker.class);
    private final JobStore jobs;
    private final TaskExecutor executor;
    private final MeterRegistry metrics;
    private final String workerId;
    public JobWorker(JobStore jobs, TaskExecutor executor, MeterRegistry metrics,
                     @Value("${taskforge.worker-id}") String workerId) {
        this.jobs = jobs; this.executor = executor; this.metrics = metrics; this.workerId = workerId;
    }

    @RabbitListener(queues=RabbitConfig.JOB_QUEUE, ackMode="MANUAL")
    public void handle(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        UUID id, token;
        try {
            String[] parts = new String(message.getBody(), StandardCharsets.UTF_8).split(":", -1);
            if (parts.length != 2) throw new IllegalArgumentException("Invalid message");
            id = UUID.fromString(parts[0]);
            token = UUID.fromString(parts[1]);
        } catch (IllegalArgumentException e) {
            channel.basicReject(tag, false); // Malformed deliveries routed by RabbitMQ to dead queue.
            return;
        }

        try {
            Optional<WorkItem> claimed = jobs.claim(id, token, workerId);
            if (claimed.isEmpty()) { channel.basicAck(tag, false); return; }
            WorkItem item = claimed.get();
            JsonNode result = null;
            String failure = null;
            long start = System.nanoTime();
            try { result = executor.execute(item.job()); }
            catch (TaskExecutor.TaskFailure e) { failure = e.getMessage(); }

            boolean committed = failure == null ? jobs.succeed(item, result) : jobs.fail(item, failure);
            metrics.timer("taskforge.execution", "type", item.job().type().name())
                    .record(System.nanoTime() - start, java.util.concurrent.TimeUnit.NANOSECONDS);
            metrics.counter("taskforge.attempts", "outcome", committed ? (failure == null ? "success" : "failure") : "stale").increment();
            // Ack only after the database transaction has committed.
            channel.basicAck(tag, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            channel.basicNack(tag, false, true);
        } catch (RuntimeException e) {
            LOG.warn("Infrastructure failure for job {}; lease recovery will handle claimed work: {}", id, e.getMessage());
            // Back off a little to avoid a tight broker redelivery loop during DB outages.
            try { Thread.sleep(250); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            channel.basicNack(tag, false, true);
        }
    }
}

package com.taskforge.service;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class MessagePublisher {
    private final RabbitTemplate rabbit;
    public MessagePublisher(RabbitTemplate rabbit) { this.rabbit = rabbit; }

    public void publish(String queue, String body, int priority) {
        MessageProperties props = new MessageProperties();
        props.setContentType("text/plain");
        props.setContentEncoding("UTF-8");
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setPriority(priority);
        CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
        try {
            rabbit.send("", queue, new Message(body.getBytes(StandardCharsets.UTF_8), props), correlation);
            var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null)
                throw new IllegalStateException("Broker did not accept message for " + queue);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Publish interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("Publish failed for " + queue, e);
        }
    }
}

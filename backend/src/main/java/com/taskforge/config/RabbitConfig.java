package com.taskforge.config;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {
    public static final String JOB_QUEUE = "taskforge.jobs";
    public static final String DEAD_QUEUE = "taskforge.dead";

    @Bean
    Queue jobsQueue() {
        // Priority is a classic-queue feature. Prefetch 1 prevents workers from hoarding jobs.
        return QueueBuilder.durable(JOB_QUEUE)
                .withArgument("x-queue-type", "classic")
                .maxPriority(9)
                .deadLetterExchange("")
                .deadLetterRoutingKey(DEAD_QUEUE)
                .build();
    }

    @Bean
    Queue deadQueue() {
        return QueueBuilder.durable(DEAD_QUEUE).withArgument("x-queue-type", "classic").build();
    }
}

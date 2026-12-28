package com.taskforge.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="taskforge.scheduler-enabled", havingValue="true", matchIfMissing=true)
public class JobScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(JobScheduler.class);
    private final JobStore jobs;
    private final SchedulerLease lease;
    public JobScheduler(JobStore jobs, SchedulerLease lease) { this.jobs = jobs; this.lease = lease; }

    @Scheduled(fixedDelayString="${taskforge.poll-ms}", initialDelay=2000)
    public void poll() {
        try {
            lease.runIfAcquired(() -> {
                for (int i = 0; i < 20 && jobs.recoverOne(); i++) { }
                for (int i = 0; i < 20 && jobs.dispatchOne(); i++) { }
                for (int i = 0; i < 20 && jobs.publishFailureOne(); i++) { }
            });
        } catch (RuntimeException e) {
            // No job is lost on a publish failure: its transaction rolls back and the next poll retries.
            LOG.warn("Scheduler poll failed; will retry: {}", e.getMessage());
        }
    }
}

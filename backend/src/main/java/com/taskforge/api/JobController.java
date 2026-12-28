package com.taskforge.api;

import com.taskforge.domain.*;
import com.taskforge.service.JobStore;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.*;

@RestController
@RequestMapping("/api/jobs")
@ConditionalOnProperty(name="taskforge.api-enabled", havingValue="true", matchIfMissing=true)
public class JobController {
    private final JobStore jobs;
    public JobController(JobStore jobs) { this.jobs = jobs; }
    @PostMapping
    public ResponseEntity<Job> create(@Valid @RequestBody CreateJob request,
                                      @RequestHeader(value="Idempotency-Key", required=false) String key) {
        Job created = jobs.create(request, key);
        return ResponseEntity.created(URI.create("/api/jobs/" + created.id())).body(created);
    }
    @GetMapping
    public JobPage list(@RequestParam(required=false) JobStatus status, @RequestParam(required=false) JobType type,
                        @RequestParam(required=false) String search, @RequestParam(defaultValue="0") int page,
                        @RequestParam(defaultValue="25") int size) {
        return jobs.list(status, type, search, page, size);
    }
    @GetMapping("/stats")
    public Map<String, Long> stats() { return jobs.stats(); }
    @GetMapping("/{id}")
    public Job get(@PathVariable UUID id) { return jobs.get(id); }
    @GetMapping("/{id}/logs")
    public List<JobLog> logs(@PathVariable UUID id) { return jobs.logs(id); }
    @PostMapping("/{id}/cancel")
    public Job cancel(@PathVariable UUID id) { return jobs.cancel(id); }
    @PostMapping("/{id}/retry")
    public Job retry(@PathVariable UUID id) { return jobs.retry(id); }
}

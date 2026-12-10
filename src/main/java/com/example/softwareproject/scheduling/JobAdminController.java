package com.example.softwareproject.scheduling;

import com.example.softwareproject.security.AuthenticatedCustomer;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Job management. Administrators only, by the /api/admin/** rule in
 * SecurityConfiguration.
 */
@RestController
@RequestMapping("/api/admin/jobs")
public class JobAdminController {

    private final JobAdministration jobs;

    JobAdminController(JobAdministration jobs) {
        this.jobs = jobs;
    }

    @GetMapping
    public List<JobDefinitionResponse> definitions() {
        return jobs.definitions().stream().map(JobDefinitionResponse::from).toList();
    }

    @PutMapping("/{name}")
    public JobDefinitionResponse update(@PathVariable String name,
                                        @Valid @RequestBody JobDefinitionRequest request) {
        return JobDefinitionResponse.from(jobs.update(name, request));
    }

    /**
     * 202 for a queued run: accepted, not done. 409 when nothing was queued,
     * with the SKIPPED run in the body saying why (scheduler.md section 11.4).
     * The administrator is taken from the token, never from the request.
     */
    @PostMapping("/{name}/runs")
    public ResponseEntity<JobRunResponse> trigger(@PathVariable String name,
                                                  @AuthenticationPrincipal AuthenticatedCustomer admin) {
        JobRun run = jobs.trigger(name, admin.id().toString());
        HttpStatus status = run.status() == JobStatus.SKIPPED ? HttpStatus.CONFLICT : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(JobRunResponse.from(run));
    }

    @GetMapping("/{name}/runs")
    public List<JobRunResponse> runs(@PathVariable String name) {
        return jobs.runs(name).stream().map(JobRunResponse::from).toList();
    }
}

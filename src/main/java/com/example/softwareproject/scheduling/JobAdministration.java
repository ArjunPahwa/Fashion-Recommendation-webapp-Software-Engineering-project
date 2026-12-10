package com.example.softwareproject.scheduling;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What an administrator can do with jobs: read and edit definitions, trigger
 * a run, read history.
 *
 * Every edit is checked before it is saved: a cron expression that does not
 * parse, a dependency on a job that does not exist, and a dependency that
 * closes a cycle are refused here (section 4.2), rather than found at runtime
 * as a deadlock or a timer that never fires.
 */
@Service
public class JobAdministration {

    private final JobStore store;
    private final JobScheduler scheduler;
    private final JobTimers timers;

    JobAdministration(JobStore store, JobScheduler scheduler, JobTimers timers) {
        this.store = store;
        this.scheduler = scheduler;
        this.timers = timers;
    }

    public List<JobDefinition> definitions() {
        return store.definitions();
    }

    public JobDefinition update(String name, JobDefinitionRequest request) {
        JobDefinition current = store.definition(name).orElseThrow(() -> new JobNotFoundException(name));
        List<JobDefinition> all = store.definitions();

        Map<String, String> problems = new TreeMap<>();
        if (request.cronExpression() != null && !CronExpression.isValidExpression(request.cronExpression())) {
            problems.put("cronExpression", "not a valid cron expression: " + request.cronExpression());
        }
        String dependsOn = request.dependsOn();
        if (dependsOn != null && all.stream().noneMatch(definition -> definition.name().equals(dependsOn))) {
            problems.put("dependsOn", "no job named " + dependsOn);
        } else {
            Map<String, String> graph = new HashMap<>();
            all.forEach(definition -> graph.put(definition.name(), definition.dependsOn()));
            graph.put(name, dependsOn);
            Optional<List<String>> cycle = DependencyGraph.findCycle(graph);
            cycle.ifPresent(path -> problems.put("dependsOn",
                    "would create a cycle: " + String.join(" -> ", path)));
        }
        if (!problems.isEmpty()) {
            throw new JobDefinitionRejectedException(name, problems);
        }

        JobDefinition saved = store.updateDefinition(new JobDefinition(
                name, request.cronExpression(), request.enabled(), dependsOn,
                request.maxAttempts(), request.backoffSeconds(), request.maxDurationMs(),
                current.lastSucceededAt(), request.version()));
        timers.register(saved);
        return saved;
    }

    public JobRun trigger(String name, String triggeredBy) {
        return scheduler.trigger(name, TriggerType.MANUAL, triggeredBy);
    }

    public List<JobRun> runs(String name) {
        store.definition(name).orElseThrow(() -> new JobNotFoundException(name));
        return store.runs(name);
    }
}

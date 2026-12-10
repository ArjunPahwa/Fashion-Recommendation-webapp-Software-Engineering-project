package com.example.softwareproject.explanation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Wires the plain-Java workflow to Ollama, the attempt table and a worker.
 *
 * One worker thread: a local model answers one request at a time anyway, so
 * more threads would only queue inside Ollama instead of here.
 */
@Configuration
class ExplanationConfiguration {

    @Bean
    OllamaExplanationModel ollamaExplanationModel(
            @Value("${app.ollama.url}") String url,
            @Value("${app.ollama.model}") String model,
            @Value("${app.ollama.seed}") int seed,
            @Value("${app.ollama.connect-timeout-ms}") long connectTimeoutMs,
            @Value("${app.ollama.read-timeout-ms}") long readTimeoutMs) {
        return new OllamaExplanationModel(url, model, seed,
                Duration.ofMillis(connectTimeoutMs), Duration.ofMillis(readTimeoutMs));
    }

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService explanationWorker(@Value("${app.explanations.queue-capacity}") int queueCapacity) {
        // Defect 28: a bounded queue that refuses work when full, rather than
        // Executors.newSingleThreadExecutor's queue, which has no limit.
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                work -> {
                    Thread thread = new Thread(work, "explanation-worker");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    @Bean
    ExplanationRequests explanationRequests(OllamaExplanationModel model, AttemptRecorder recorder,
                                            ExecutorService explanationWorker) {
        return new ExplanationRequests(new ExplanationWorkflow(model, recorder), model.name(), explanationWorker);
    }
}

package com.example.softwareproject.explanation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Defect 28: the explanation worker's queue is bounded, and a full queue
 * refuses work rather than holding it. ExplanationRequests turns the refusal
 * into templates.
 */
class ExplanationWorkerTest {

    @Test
    @DisplayName("Beyond its capacity the worker refuses work (defect 28)")
    void queueIsBounded() throws InterruptedException {
        ExecutorService worker = new ExplanationConfiguration().explanationWorker(2);
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            worker.execute(() -> {
                busy.countDown();
                await(release);
            });
            assertTrue(busy.await(5, TimeUnit.SECONDS));
            worker.execute(() -> { });
            worker.execute(() -> { });

            assertThrows(RejectedExecutionException.class, () -> worker.execute(() -> { }),
                    "a third waiting task was accepted into a queue of two");
        } finally {
            release.countDown();
            worker.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

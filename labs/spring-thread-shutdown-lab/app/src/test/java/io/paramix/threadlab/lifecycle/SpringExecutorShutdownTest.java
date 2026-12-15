package io.paramix.threadlab.lifecycle;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring'in {@link ThreadPoolTaskExecutor}'ı context kapanırken ne yapar? Boot'taki karşılıkları:
 * {@code spring.task.execution.shutdown.await-termination} ve {@code await-termination-period}.
 * Faz süresi ({@code spring.lifecycle.timeout-per-shutdown-phase}) testi hızlandırmak için 1 sn.
 */
class SpringExecutorShutdownTest {

    private static final long PHASE_TIMEOUT_MS = 1_000;

    @Test
    void byDefaultTheLifecyclePhaseWaitsForTheRunningTask() throws Exception {
        try (Harness h = new Harness(false, 0)) {
            h.submit("work", 500);
            long closeMs = h.closeContext();

            assertThat(h.outcomeLater("work")).isEqualTo("finished");
            assertThat(closeMs).isGreaterThanOrEqualTo(400);
        }
    }

    @Test
    void byDefaultATaskThatOutlivesThePhaseTimeoutIsInterrupted() throws Exception {
        try (Harness h = new Harness(false, 0)) {
            h.submit("long", 5_000);
            long closeMs = h.closeContext();

            assertThat(h.outcomeLater("long")).isEqualTo("interrupted");
            assertThat(closeMs).isBetween(PHASE_TIMEOUT_MS - 100, 3_000L);
        }
    }

    @Test
    void awaitTerminationWithoutAPeriodDoesNotBlockClose() throws Exception {
        try (Harness h = new Harness(true, 0)) {
            h.submit("work", 800);
            long closeMs = h.closeContext();

            assertThat(closeMs).as("close() beklemedi").isLessThan(500);
            assertThat(h.outcomeLater("work")).as("görev container kapanırken arkada bitti").isEqualTo("finished");
        }
    }

    @Test
    void awaitTerminationWithAPeriodBlocksCloseUntilTheQueueIsDrained() throws Exception {
        try (Harness h = new Harness(true, 3)) {
            h.submit("first", 500);
            h.submit("queued", 300); // tek thread: kuyrukta bekliyor
            long closeMs = h.closeContext();

            assertThat(h.outcomeLater("first")).isEqualTo("finished");
            assertThat(h.outcomeLater("queued")).isEqualTo("finished");
            assertThat(closeMs).isGreaterThanOrEqualTo(700);
        }
    }

    /** Tek thread'lik bir ThreadPoolTaskExecutor bean'i olan küçük bir Spring context'i. */
    static final class Harness implements AutoCloseable {

        private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        private final java.util.Map<String, AtomicReference<String>> outcomes = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Map<String, CountDownLatch> done = new java.util.concurrent.ConcurrentHashMap<>();
        private final CountDownLatch firstStarted = new CountDownLatch(1);

        Harness(boolean awaitTermination, int awaitTerminationSeconds) {
            context.registerBean("lifecycleProcessor", DefaultLifecycleProcessor.class, () -> {
                DefaultLifecycleProcessor processor = new DefaultLifecycleProcessor();
                processor.setTimeoutPerShutdownPhase(PHASE_TIMEOUT_MS);
                return processor;
            });
            context.registerBean("executor", ThreadPoolTaskExecutor.class, () -> {
                ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
                executor.setCorePoolSize(1);
                executor.setThreadNamePrefix("lab-");
                executor.setWaitForTasksToCompleteOnShutdown(awaitTermination);
                executor.setAwaitTerminationSeconds(awaitTerminationSeconds);
                return executor;
            });
            context.refresh();
        }

        void submit(String name, long workMs) throws InterruptedException {
            AtomicReference<String> outcome = new AtomicReference<>("not started");
            CountDownLatch latch = new CountDownLatch(1);
            outcomes.put(name, outcome);
            done.put(name, latch);
            context.getBean(ThreadPoolTaskExecutor.class).execute(() -> {
                firstStarted.countDown();
                try {
                    Thread.sleep(workMs);
                    outcome.set("finished");
                } catch (InterruptedException e) {
                    outcome.set("interrupted");
                } finally {
                    latch.countDown();
                }
            });
            firstStarted.await(2, TimeUnit.SECONDS);
        }

        long closeContext() {
            long start = System.nanoTime();
            context.close();
            return (System.nanoTime() - start) / 1_000_000;
        }

        String outcome(String name) {
            return outcomes.get(name).get();
        }

        String outcomeLater(String name) throws InterruptedException {
            done.get(name).await(5, TimeUnit.SECONDS);
            return outcome(name);
        }

        @Override
        public void close() throws InterruptedException {
            if (context.isActive()) {
                context.close();
            }
            for (CountDownLatch latch : done.values()) {
                latch.await(5, TimeUnit.SECONDS);
            }
        }
    }
}

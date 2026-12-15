package io.paramix.threadlab.pricing;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HistoricalPriceTaskExecutorTest {

    private HistoricalPriceTaskExecutor executor;

    @AfterEach
    void tearDown() {
        MDC.clear();
        if (executor != null) {
            executor.destroy();
        }
    }

    private HistoricalPriceTaskExecutor create(int poolSize, int queueCapacity, Duration shutdownTimeout) {
        executor = new HistoricalPriceTaskExecutor(poolSize, queueCapacity, shutdownTimeout, (MeterRegistry) null);
        return executor;
    }

    @Test
    void propagatesCallerMdcAndCleansWorkerAfterwards() {
        create(1, 10, Duration.ofSeconds(5));

        MDC.put("traceId", "abc");
        assertThat(executor.supplyAsync(() -> MDC.get("traceId")).join()).isEqualTo("abc");

        MDC.clear();
        assertThat(executor.supplyAsync(() -> MDC.get("traceId")).join()).isNull();
    }

    @Test
    void failsFastAfterShutdownInsteadOfReturningAFutureThatNeverCompletes() {
        create(1, 10, Duration.ofSeconds(5)).destroy();

        assertThatThrownBy(() -> executor.supplyAsync(() -> "x"))
                .isInstanceOf(RejectedExecutionException.class);
    }

    @Test
    void runsOnCallerThreadWhenSaturatedAndCountsIt() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        executor = new HistoricalPriceTaskExecutor(1, 1, Duration.ofSeconds(5), registry);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);

        CompletableFuture<String> blocker = executor.supplyAsync(() -> {
            started.countDown();
            await(release);
            return "blocker";
        });
        started.await();
        CompletableFuture<String> queued = executor.supplyAsync(() -> "queued");

        String callerThread = Thread.currentThread().getName();
        CompletableFuture<String> overflow = executor.supplyAsync(() -> Thread.currentThread().getName());

        assertThat(overflow.join()).isEqualTo(callerThread);
        assertThat(registry.get("executor.caller.runs").functionCounter().count()).isEqualTo(1.0);
        assertThat(registry.find("executor.pool.size").gauge()).isNotNull();

        release.countDown();
        assertThat(blocker.join()).isEqualTo("blocker");
        assertThat(queued.join()).isEqualTo("queued");
    }

    @Test
    void timeoutFailsFutureAndInterruptsWorker() throws Exception {
        create(1, 10, Duration.ofSeconds(5));
        CountDownLatch interrupted = new CountDownLatch(1);

        CompletableFuture<String> future = executor.supplyAsync(() -> {
            try {
                Thread.sleep(10_000);
                return "too late";
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw new IllegalStateException(e);
            }
        }, Duration.ofMillis(100));

        assertThatThrownBy(future::join).isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(TimeoutException.class);
        assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();

        // the worker is free again and its interrupt flag was cleared
        assertThat(executor.supplyAsync(() -> Thread.currentThread().isInterrupted()).join()).isFalse();
    }

    @Test
    void cancellingQueuedFutureMeansSupplierNeverRuns() throws Exception {
        create(1, 10, Duration.ofSeconds(5));
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        executor.supplyAsync(() -> {
            started.countDown();
            await(release);
            return null;
        });
        started.await();

        AtomicBoolean ran = new AtomicBoolean();
        CompletableFuture<String> queued = executor.supplyAsync(() -> {
            ran.set(true);
            return "x";
        });
        queued.cancel(true);
        release.countDown();

        assertThat(executor.supplyAsync(() -> "after").join()).isEqualTo("after");
        assertThat(ran.get()).isFalse();
    }

    @Test
    void nestedSubmissionFromOwnWorkerDoesNotDeadlock() {
        create(1, 10, Duration.ofSeconds(5));

        CompletableFuture<String> outer = executor.supplyAsync(
                () -> executor.supplyAsync(() -> "inner").join());

        assertThat(outer.orTimeout(2, TimeUnit.SECONDS).join()).isEqualTo("inner");
    }

    @Test
    void destroyLetsRunningAndQueuedTasksFinishWithinTimeout() {
        create(1, 10, Duration.ofSeconds(5));
        CompletableFuture<String> running = executor.supplyAsync(() -> {
            sleep(200);
            return "running";
        });
        CompletableFuture<String> queued = executor.supplyAsync(() -> "queued");

        executor.destroy();

        assertThat(running).isCompletedWithValue("running");
        assertThat(queued).isCompletedWithValue("queued");
    }

    @Test
    void destroyCompletesQueuedFuturesWhenTimeoutExpires() {
        create(1, 10, Duration.ofMillis(100));
        CompletableFuture<String> stuck = executor.supplyAsync(() -> {
            sleep(10_000);
            return "stuck";
        });
        CompletableFuture<String> queued = executor.supplyAsync(() -> "queued");

        executor.destroy();

        assertThat(stuck).isCompletedExceptionally();
        assertThatThrownBy(queued::join).isInstanceOf(CancellationException.class);
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new HistoricalPriceTaskExecutor(0, 10, Duration.ofSeconds(1), (MeterRegistry) null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pool-size");
        assertThatThrownBy(() -> new HistoricalPriceTaskExecutor(1, 0, Duration.ofSeconds(1), (MeterRegistry) null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("queue-capacity");
        assertThatThrownBy(() -> new HistoricalPriceTaskExecutor(1, 1, Duration.ofSeconds(-1), (MeterRegistry) null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("shutdown-timeout");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

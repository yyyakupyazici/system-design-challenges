package io.paramix.threadlab.pricing;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.binder.jvm.ExecutorServiceMetrics;
import io.paramix.threadlab.lifecycle.ShutdownJournal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Liste ekranları için geçmiş fiyatları paralel ama sınırlı biçimde getiren havuz.
 *
 * <p>Garantiler:
 * <ul>
 *   <li><b>Sınırlı:</b> sabit thread sayısı ve sabit kuyruk. İkisi de doluysa görev atılmaz, çağıranın
 *       thread'inde çalışır (backpressure).</li>
 *   <li><b>Asla asılı kalmaz:</b> dönen her future tamamlanır. Kapanıştan sonra gelen görev sessizce atılmaz,
 *       {@link RejectedExecutionException} fırlatır. Hiç başlamamış görevler {@link CancellationException} ile biter.</li>
 *   <li><b>İptal worker'a ulaşır:</b> future zaman aşımına uğrarsa ya da iptal edilirse görev kuyruktan
 *       düşer veya çalışan worker interrupt edilir. {@link CompletableFuture#cancel} bunu tek başına yapmaz.</li>
 *   <li><b>Kendini kilitlemez:</b> havuzun kendi thread'inden yapılan çağrı aynı thread'de çalışır.</li>
 *   <li><b>MDC aktarılır:</b> çağıranın MDC'si görevde görünür, worker'ın MDC'si sonra geri yüklenir.</li>
 * </ul>
 *
 * <p>Bilerek {@link java.util.concurrent.Executor} implement etmiyor: context'te bir {@code Executor} bean'i
 * olursa Spring Boot kendi {@code applicationTaskExecutor}'ını kurmaz ve {@code @Async} bu havuza kayabilir.
 * Kapanışı Spring'in executor fazına katılmadan, {@link #destroy()} içinde kendisi yapar.
 */
@Component
public class HistoricalPriceTaskExecutor implements DisposableBean {

    static final String NAME = "historical-price";

    private static final Logger log = LoggerFactory.getLogger(HistoricalPriceTaskExecutor.class);

    private final ThreadPoolExecutor executor;
    private final Duration shutdownTimeout;
    private final LongAdder callerRuns = new LongAdder();

    @Autowired
    public HistoricalPriceTaskExecutor(HistoricalPriceProperties properties, ObjectProvider<MeterRegistry> meterRegistry) {
        this(properties.poolSize(), properties.queueCapacity(), properties.shutdownTimeout(), meterRegistry.getIfUnique());
    }

    HistoricalPriceTaskExecutor(int poolSize, int queueCapacity, Duration shutdownTimeout,
                                @Nullable MeterRegistry meterRegistry) {
        if (poolSize < 1) {
            throw new IllegalArgumentException("historical-price.executor.pool-size must be >= 1 but was " + poolSize);
        }
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("historical-price.executor.queue-capacity must be >= 1 but was " + queueCapacity);
        }
        Objects.requireNonNull(shutdownTimeout, "shutdownTimeout");
        if (shutdownTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "historical-price.executor.shutdown-timeout must not be negative but was " + shutdownTimeout);
        }
        this.shutdownTimeout = shutdownTimeout;

        AtomicInteger threadCounter = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(
                poolSize,
                poolSize,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                runnable -> new WorkerThread(runnable, NAME + "-" + threadCounter.incrementAndGet(), this),
                this::onRejected);
        this.executor.allowCoreThreadTimeOut(true);

        if (meterRegistry != null) {
            bindMetrics(meterRegistry);
        }
    }

    /**
     * {@code supplier}'ı havuzda çalıştırır. Dönen future her zaman tamamlanır; iptal edilirse worker interrupt edilir.
     *
     * @throws RejectedExecutionException havuz kapatıldıysa
     */
    public <T> CompletableFuture<T> supplyAsync(Supplier<T> supplier) {
        return submit(supplier, null);
    }

    /**
     * {@link #supplyAsync(Supplier)} gibi, ama {@code timeout} sonunda future {@link java.util.concurrent.TimeoutException}
     * ile biter ve worker interrupt edilir. Thread'in gerçekten boşa çıkması, supplier'ın interrupt'a tepki vermesine bağlı.
     */
    public <T> CompletableFuture<T> supplyAsync(Supplier<T> supplier, Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive but was " + timeout);
        }
        return submit(supplier, timeout);
    }

    private <T> CompletableFuture<T> submit(Supplier<T> supplier, @Nullable Duration timeout) {
        Objects.requireNonNull(supplier, "supplier");

        if (isWorkerOfThisPool()) {
            // Kendi havuzuna görev verip bekleyen bir görev havuzu kilitleyebilir: burada çalıştır.
            try {
                return CompletableFuture.completedFuture(supplier.get());
            } catch (Throwable t) {
                return CompletableFuture.failedFuture(t);
            }
        }

        PriceTask<T> task = PriceTask.create(supplier, MDC.getCopyOfContextMap());
        executor.execute(task);

        CompletableFuture<T> result = task.result;
        if (timeout != null) {
            result.orTimeout(timeout.toNanos(), TimeUnit.NANOSECONDS);
        }
        result.whenComplete((value, failure) -> {
            if (failure != null) {
                task.cancel(true); // kuyruktaysa hiç çalışmaz, çalışıyorsa worker interrupt edilir
            }
        });
        return result;
    }

    private void onRejected(Runnable task, ThreadPoolExecutor pool) {
        if (pool.isShutdown()) {
            // CallerRunsPolicy burada görevi sessizce atardı ve future hiç tamamlanmazdı
            throw new RejectedExecutionException(NAME + " executor is shut down");
        }
        callerRuns.increment();
        log.debug("{} executor saturated, running task on caller thread {}", NAME, Thread.currentThread().getName());
        task.run();
    }

    private boolean isWorkerOfThisPool() {
        return Thread.currentThread() instanceof WorkerThread worker && worker.owner == this;
    }

    private void bindMetrics(MeterRegistry registry) {
        new ExecutorServiceMetrics(executor, NAME, Tags.empty()).bindTo(registry);
        FunctionCounter.builder("executor.caller.runs", callerRuns, LongAdder::sum)
                .tag("name", NAME)
                .description("Tasks run on the caller thread because the pool and queue were full")
                .register(registry);
    }

    /** Spring context kapanırken, bean'ler yok edilirken çağrılır: HTTP istekleri bu noktada çoktan bitmiştir. */
    @Override
    public void destroy() {
        ShutdownJournal.record("HistoricalPriceTaskExecutor.destroy()");
        executor.shutdown();
        try {
            if (!executor.awaitTermination(shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                forceShutdown();
                if (!executor.awaitTermination(1, TimeUnit.SECONDS)) {
                    log.error("{} executor still has running tasks after forced shutdown", NAME);
                }
            }
        } catch (InterruptedException e) {
            forceShutdown();
            Thread.currentThread().interrupt();
        }
    }

    private void forceShutdown() {
        List<Runnable> neverStarted = executor.shutdownNow();
        neverStarted.forEach(runnable -> {
            if (runnable instanceof Future<?> future) {
                future.cancel(false);
            }
        });
        log.warn("{} executor did not terminate within {}; interrupted running tasks and cancelled {} queued tasks",
                NAME, shutdownTimeout, neverStarted.size());
    }

    private static void setMdc(@Nullable Map<String, String> contextMap) {
        if (contextMap == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(contextMap);
        }
    }

    /**
     * Kuyruktaki iş: çağırana dönen {@link CompletableFuture} ile havuzun çalıştırdığı, interrupt edilebilen
     * {@link FutureTask}'ı birbirine bağlar. Biri biterse ya da iptal olursa diğeri de haberdar olur.
     */
    private static final class PriceTask<T> extends FutureTask<Void> {

        private final CompletableFuture<T> result;

        private PriceTask(Runnable body, CompletableFuture<T> result) {
            super(body, null);
            this.result = result;
        }

        static <T> PriceTask<T> create(Supplier<T> supplier, @Nullable Map<String, String> callerMdc) {
            CompletableFuture<T> result = new CompletableFuture<>();
            Runnable body = () -> {
                if (result.isDone()) {
                    return; // kuyrukta beklerken zaman aşımına uğradı ya da iptal edildi
                }
                Map<String, String> previousMdc = MDC.getCopyOfContextMap();
                setMdc(callerMdc);
                try {
                    result.complete(supplier.get());
                } catch (Throwable t) {
                    // Thread'in sahibi havuz: görev burada bitiyor, havuz bayrağı bir sonraki görevden önce temizler
                    result.completeExceptionally(t);
                } finally {
                    setMdc(previousMdc);
                }
            };
            return new PriceTask<>(body, result);
        }

        @Override
        protected void done() {
            if (isCancelled()) {
                result.completeExceptionally(new CancellationException(NAME + " task cancelled before completion"));
            }
        }
    }

    /** Daemon: iş sadece okuma; takılan bir worker JVM'in kapanmasını engellememeli. Düzgün kapanış destroy()'da. */
    private static final class WorkerThread extends Thread {

        private final HistoricalPriceTaskExecutor owner;

        WorkerThread(Runnable runnable, String name, HistoricalPriceTaskExecutor owner) {
            super(runnable, name);
            this.owner = owner;
            setDaemon(true);
        }
    }
}

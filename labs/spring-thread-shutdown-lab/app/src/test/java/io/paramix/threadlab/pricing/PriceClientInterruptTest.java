package io.paramix.threadlab.pricing;

import io.paramix.threadlab.pricing.PriceServiceProperties.ClientType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Executor timeout'ta worker'ı interrupt eder, ama thread'in gerçekten boşalıp boşalmadığına HTTP istemcisi
 * karar verir. Sunucu bağlantıyı kabul edip hiç cevap vermiyor; read timeout 1,5 sn, çağrı timeout'u 300 ms.
 */
class PriceClientInterruptTest {

    private static final Duration READ_TIMEOUT = Duration.ofMillis(1_500);

    private ServerSocket server;
    private final List<Socket> accepted = new CopyOnWriteArrayList<>();
    private HistoricalPriceTaskExecutor executor;

    @BeforeEach
    void startSilentServer() throws IOException {
        server = new ServerSocket(0);
        Thread.ofPlatform().daemon().start(() -> {
            while (!server.isClosed()) {
                try {
                    accepted.add(server.accept()); // isteği okur gibi yap, cevap yazma
                } catch (IOException e) {
                    return;
                }
            }
        });
        executor = new HistoricalPriceTaskExecutor(2, 10, Duration.ofSeconds(5), null);
    }

    @AfterEach
    void stop() throws IOException {
        executor.destroy();
        server.close();
        for (Socket socket : accepted) {
            socket.close();
        }
    }

    @Test
    void jdkClientIsAbortedByInterruptSoTheWorkerIsFreedRightAway() throws Exception {
        WorkerTiming timing = callThroughExecutor(ClientType.JDK);

        assertThat(timing.futureFailedWith).isInstanceOf(TimeoutException.class);
        assertThat(timing.workerBusyMs).as("worker timeout'tan hemen sonra boşaldı").isLessThan(1_000);
        assertThat(timing.workerFailure).isInstanceOf(ResourceAccessException.class)
                .hasMessageContaining("interrupted");
    }

    @Test
    void simpleClientIgnoresInterruptSoTheWorkerStaysBusyUntilReadTimeout() throws Exception {
        WorkerTiming timing = callThroughExecutor(ClientType.SIMPLE);

        assertThat(timing.futureFailedWith).isInstanceOf(TimeoutException.class);
        assertThat(timing.workerBusyMs).as("çağıran 300 ms'de vazgeçti, worker read timeout'a kadar takıldı")
                .isGreaterThanOrEqualTo(READ_TIMEOUT.toMillis() - 100);
        assertThat(timing.workerFailure).isInstanceOf(ResourceAccessException.class)
                .hasRootCauseInstanceOf(SocketTimeoutException.class);
    }

    @Test
    void readTimeoutAloneProtectsTheCallerEvenWithoutAnExecutor() {
        PriceClient client = client(ClientType.SIMPLE);
        long start = System.nanoTime();

        assertThatThrownBy(() -> client.historicalPrice("BTC", LocalDate.of(2026, 12, 1)))
                .isInstanceOf(ResourceAccessException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(READ_TIMEOUT.toMillis() - 100, 4_000L);
    }

    private WorkerTiming callThroughExecutor(ClientType type) throws Exception {
        PriceClient client = client(type);
        WorkerTiming timing = new WorkerTiming();
        AtomicLong startedAt = new AtomicLong();
        CountDownLatch workerDone = new CountDownLatch(1);

        CompletableFuture<Object> future = executor.supplyAsync(() -> {
            startedAt.set(System.nanoTime());
            try {
                return client.historicalPrice("BTC", LocalDate.of(2026, 12, 1));
            } catch (RuntimeException e) {
                timing.workerFailure = e;
                throw e;
            } finally {
                timing.workerBusyMs = (System.nanoTime() - startedAt.get()) / 1_000_000;
                workerDone.countDown();
            }
        }, Duration.ofMillis(300));

        try {
            future.join();
        } catch (CompletionException e) {
            timing.futureFailedWith = e.getCause();
        }
        assertThat(workerDone.await(5, TimeUnit.SECONDS)).isTrue();
        return timing;
    }

    private PriceClient client(ClientType type) {
        PriceServiceProperties properties = new PriceServiceProperties(
                "http://localhost:" + server.getLocalPort(), type, Duration.ofSeconds(1), READ_TIMEOUT);
        return new PriceClient(RestClient.builder(), properties, new MockEnvironment());
    }

    static final class WorkerTiming {
        volatile Throwable futureFailedWith;
        volatile Throwable workerFailure;
        volatile long workerBusyMs;
    }
}

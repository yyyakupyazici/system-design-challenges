package io.paramix.threadlab.lifecycle;

import io.paramix.threadlab.ThreadLabApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Kapanış başladığında hâlâ süren bir HTTP isteğine ne olur? {@code server.shutdown=graceful} (Boot 3.4+
 * varsayılan) isteği bitirir; {@code immediate} keser.
 */
class GracefulShutdownTest {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @BeforeEach
    void reset() {
        ShutdownJournal.reset();
    }

    @Test
    void gracefulShutdownLetsTheInFlightRequestFinish() throws Exception {
        ConfigurableApplicationContext context = start("graceful");
        CompletableFuture<HttpResponse<String>> response = slowRequest(context, 1_500);

        long closeMs = closeTimed(context);

        assertThat(response.get(5, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(closeMs).as("close() isteğin bitmesini bekledi").isGreaterThanOrEqualTo(1_000);
        assertThat(ShutdownJournal.events()).containsSubsequence(
                "slow request started", "readiness REFUSING_TRAFFIC", "slow request finished",
                "HistoricalPriceTaskExecutor.destroy()");
    }

    @Test
    void immediateShutdownCutsTheInFlightRequest() throws Exception {
        ConfigurableApplicationContext context = start("immediate");
        CompletableFuture<HttpResponse<String>> response = slowRequest(context, 1_500);

        closeTimed(context);

        Throwable failure = null;
        try {
            response.get(5, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            failure = e.getCause();
        }
        assertThat(failure).as("istemci cevabı alamadı").isInstanceOf(java.io.IOException.class);
    }

    private static ConfigurableApplicationContext start(String shutdownMode) {
        return new SpringApplicationBuilder(ThreadLabApplication.class)
                .run("--server.port=0", "--server.shutdown=" + shutdownMode,
                        "--lab.scheduling.enabled=false", "--spring.main.banner-mode=off");
    }

    private CompletableFuture<HttpResponse<String>> slowRequest(ConfigurableApplicationContext context, long ms) {
        String port = context.getEnvironment().getProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/slow?ms=" + ms)).build();
        CompletableFuture<HttpResponse<String>> response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        await().atMost(Duration.ofSeconds(5))
                .until(() -> ShutdownJournal.events().contains("slow request started"));
        return response;
    }

    private static long closeTimed(ConfigurableApplicationContext context) {
        long start = System.nanoTime();
        context.close();
        return (System.nanoTime() - start) / 1_000_000;
    }
}

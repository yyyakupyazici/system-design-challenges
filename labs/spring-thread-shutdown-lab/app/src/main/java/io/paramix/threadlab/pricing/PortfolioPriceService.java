package io.paramix.threadlab.pricing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

/**
 * Bir portföydeki varlıkların geçmiş fiyatlarını paralel getirir. Yavaş ya da hatalı bir fiyat bütün
 * listeyi bekletmez: o satır {@code TIMEOUT} ya da {@code ERROR} olarak döner, diğerleri gelir.
 */
@Service
public class PortfolioPriceService {

    private static final Logger log = LoggerFactory.getLogger(PortfolioPriceService.class);

    private final HistoricalPriceTaskExecutor executor;
    private final PriceClient priceClient;
    private final Duration callTimeout;

    public PortfolioPriceService(HistoricalPriceTaskExecutor executor, PriceClient priceClient,
                                 HistoricalPriceProperties properties) {
        this.executor = executor;
        this.priceClient = priceClient;
        this.callTimeout = properties.callTimeout();
    }

    public PortfolioPrices prices(List<String> symbols, LocalDate date) {
        long start = System.nanoTime();
        Map<String, CompletableFuture<BigDecimal>> futures = new LinkedHashMap<>();
        for (String symbol : symbols) {
            futures.computeIfAbsent(symbol, s ->
                    executor.supplyAsync(() -> priceClient.historicalPrice(s, date), callTimeout));
        }

        // Her future mutlaka tamamlanır (timeout'lu), bu yüzden join() asılı kalamaz
        List<PriceResult> results = futures.entrySet().stream()
                .map(entry -> entry.getValue()
                        .handle((price, failure) -> toResult(entry.getKey(), price, failure))
                        .join())
                .toList();

        long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
        log.info("fetched {} prices in {} ms", results.size(), elapsedMs);
        return new PortfolioPrices(date, results, elapsedMs);
    }

    private static PriceResult toResult(String symbol, BigDecimal price, Throwable failure) {
        if (failure == null) {
            return new PriceResult(symbol, price, Status.OK, null);
        }
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof TimeoutException) {
            return new PriceResult(symbol, null, Status.TIMEOUT, "price call exceeded its time limit");
        }
        if (cause instanceof CancellationException) {
            return new PriceResult(symbol, null, Status.CANCELLED, "application is shutting down");
        }
        return new PriceResult(symbol, null, Status.ERROR, cause.getClass().getSimpleName());
    }

    public enum Status { OK, TIMEOUT, ERROR, CANCELLED }

    public record PriceResult(String symbol, BigDecimal price, Status status, String error) {
    }

    public record PortfolioPrices(LocalDate date, List<PriceResult> prices, long elapsedMs) {
    }
}

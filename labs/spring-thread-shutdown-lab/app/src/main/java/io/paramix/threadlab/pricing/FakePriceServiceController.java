package io.paramix.threadlab.pricing;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;

/**
 * Lab için sahte dış fiyat servisi. {@code SLOW-} ile başlayan semboller {@code fake-price-service.slow-delay}
 * kadar (varsayılan 30 sn) bekler, yani cevap vermeyen bir servisi taklit eder. {@code FAIL-} ile başlayanlar
 * 500 döner, diğerleri 50 ms'de cevap verir.
 */
@RestController
public class FakePriceServiceController {

    private final Duration slowDelay;

    public FakePriceServiceController(@Value("${fake-price-service.slow-delay:30s}") Duration slowDelay) {
        this.slowDelay = slowDelay;
    }

    @GetMapping("/fake-price-service/prices/{symbol}")
    public PriceClient.HistoricalPrice price(@PathVariable String symbol,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date)
            throws InterruptedException {
        if (symbol.startsWith("FAIL-")) {
            throw new IllegalStateException("fake price service failure");
        }
        Thread.sleep(symbol.startsWith("SLOW-") ? slowDelay.toMillis() : 50);
        BigDecimal price = BigDecimal.valueOf(Math.floorMod(symbol.hashCode() + date.getDayOfYear(), 100_000))
                .divide(BigDecimal.TEN, 2, RoundingMode.HALF_UP);
        return new PriceClient.HistoricalPrice(symbol, date, price);
    }
}

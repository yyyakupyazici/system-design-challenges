package io.paramix.threadlab.pricing;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Fiyat havuzunun ayarları. Yanlış bir değer uygulamayı açılışta, anlaşılır bir hatayla durdurur.
 *
 * @param poolSize        aynı anda fiyat servisine gidebilecek en fazla istek
 * @param queueCapacity   havuz doluyken bekleyebilecek görev sayısı; dolunca görev çağıranın thread'inde çalışır
 * @param callTimeout     tek bir fiyat çağrısının en fazla süresi; dolunca worker interrupt edilir
 * @param shutdownTimeout kapanışta çalışan görevlerin bitmesi için beklenen en fazla süre
 */
@Validated
@ConfigurationProperties("historical-price.executor")
public record HistoricalPriceProperties(
        @Min(1) @DefaultValue("8") int poolSize,
        @Min(1) @DefaultValue("500") int queueCapacity,
        @NotNull @DefaultValue("2s") Duration callTimeout,
        @NotNull @DefaultValue("10s") Duration shutdownTimeout) {
}

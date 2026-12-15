package io.paramix.threadlab.pricing;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Dış fiyat servisine bağlanan HTTP istemcisinin ayarları.
 *
 * @param baseUrl        fiyat servisinin adresi; boşsa uygulamanın kendi içindeki sahte servis kullanılır
 * @param clientType     {@code JDK} (java.net.http.HttpClient) ya da {@code SIMPLE} (HttpURLConnection)
 * @param connectTimeout bağlantı kurma süresi sınırı
 * @param readTimeout    cevap bekleme süresi sınırı: interrupt'ı duymayan istemcide thread'i kurtaran tek şey
 */
@Validated
@ConfigurationProperties("price-service")
public record PriceServiceProperties(
        @DefaultValue("") String baseUrl,
        @NotNull @DefaultValue("JDK") ClientType clientType,
        @NotNull @DefaultValue("1s") Duration connectTimeout,
        @NotNull @DefaultValue("3s") Duration readTimeout) {

    public enum ClientType {
        /** Spring {@code JdkClientHttpRequestFactory}: interrupt gelince isteği iptal eder, thread hemen boşalır. */
        JDK,
        /** Spring {@code SimpleClientHttpRequestFactory}: klasik socket okuması, interrupt'ı duymaz. */
        SIMPLE
    }
}

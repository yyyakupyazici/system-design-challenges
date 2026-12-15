package io.paramix.threadlab.pricing;

import org.springframework.core.env.Environment;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.LocalDate;

/**
 * Dış fiyat servisinin istemcisi. İki iş yapar: timeout'ları her zaman koyar ve hangi HTTP istemcisinin
 * kullanılacağını ayardan seçer.
 *
 * <p>Hangi istemcinin seçildiği, executor'ın interrupt'ının işe yarayıp yaramadığını belirler:
 * {@code JDK} istemcisinde interrupt bekleyen isteği iptal eder; {@code SIMPLE} istemcisinde (klasik socket)
 * platform thread'i read timeout dolana kadar takılı kalır. Bkz. {@code PriceClientInterruptTest}.
 */
@Component
public class PriceClient {

    private final RestClient restClient;
    private final PriceServiceProperties properties;
    private final Environment environment;

    public PriceClient(RestClient.Builder builder, PriceServiceProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
        this.restClient = builder.requestFactory(requestFactory(properties)).build();
    }

    static ClientHttpRequestFactory requestFactory(PriceServiceProperties properties) {
        return switch (properties.clientType()) {
            case JDK -> {
                HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
                JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
                factory.setReadTimeout(properties.readTimeout());
                yield factory;
            }
            case SIMPLE -> {
                SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
                factory.setConnectTimeout(properties.connectTimeout());
                factory.setReadTimeout(properties.readTimeout());
                yield factory;
            }
        };
    }

    public BigDecimal historicalPrice(String symbol, LocalDate date) {
        HistoricalPrice price = restClient.get()
                .uri(baseUrl() + "/fake-price-service/prices/{symbol}?date={date}", symbol, date)
                .retrieve()
                .body(HistoricalPrice.class);
        if (price == null) {
            throw new IllegalStateException("empty price response for " + symbol);
        }
        return price.price();
    }

    private String baseUrl() {
        if (!properties.baseUrl().isBlank()) {
            return properties.baseUrl();
        }
        // Lab kolaylığı: sahte servis aynı uygulamanın içinde; port sunucu açıldıktan sonra belli oluyor
        return "http://localhost:" + environment.getProperty("local.server.port", "8080");
    }

    public record HistoricalPrice(String symbol, LocalDate date, BigDecimal price) {
    }
}

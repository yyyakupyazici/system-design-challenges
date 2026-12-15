package io.paramix.threadlab.pricing;

import io.paramix.threadlab.pricing.PortfolioPriceService.PortfolioPrices;
import io.paramix.threadlab.pricing.PortfolioPriceService.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;

import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Uçtan uca: {@code /api/prices} sembolleri paralel getirir. Yavaş sembol bütün listeyi bekletmez,
 * hatalı sembol diğerlerini bozmaz.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "historical-price.executor.call-timeout=500ms",
        "fake-price-service.slow-delay=2s",
        "lab.scheduling.enabled=false"
})
class PriceEndpointTest {

    @Autowired
    TestRestTemplate rest;

    @Test
    void slowAndFailingSymbolsDoNotHoldUpTheRestOfTheList() {
        PortfolioPrices response = rest.getForObject(
                "/api/prices?symbols=BTC,ETH,SLOW-XRP,FAIL-DOGE&date=2026-12-01", PortfolioPrices.class);

        Map<String, Status> statuses = response.prices().stream()
                .collect(Collectors.toMap(PortfolioPriceService.PriceResult::symbol, PortfolioPriceService.PriceResult::status));
        assertThat(statuses).containsExactlyInAnyOrderEntriesOf(Map.of(
                "BTC", Status.OK, "ETH", Status.OK, "SLOW-XRP", Status.TIMEOUT, "FAIL-DOGE", Status.ERROR));
        assertThat(response.prices()).filteredOn(p -> p.status() == Status.OK).allSatisfy(p -> assertThat(p.price()).isNotNull());
        assertThat(response.elapsedMs()).as("en yavaş çağrının 2 sn'sini değil, 500 ms'lik sınırı bekledi").isLessThan(1_500);
    }
}

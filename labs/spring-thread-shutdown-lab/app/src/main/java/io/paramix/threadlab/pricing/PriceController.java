package io.paramix.threadlab.pricing;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** {@code GET /api/prices?symbols=BTC,ETH,SLOW-XRP&date=2026-12-01} */
@Validated
@RestController
@RequestMapping("/api/prices")
public class PriceController {

    private final PortfolioPriceService service;

    public PriceController(PortfolioPriceService service) {
        this.service = service;
    }

    @GetMapping
    public PortfolioPriceService.PortfolioPrices prices(
            @RequestParam @NotEmpty @Size(max = 200) List<String> symbols,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.prices(symbols, date != null ? date : LocalDate.now().minusDays(1));
    }
}

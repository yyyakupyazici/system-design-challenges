package io.paramix.threadlab.async;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.CompletableFuture;

/** {@code GET /api/reports?name=daily}: {@code @Async} görevin hangi thread'de ve hangi requestId ile çalıştığını döner. */
@RestController
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/api/reports")
    public CompletableFuture<ReportService.ReportResult> report(@RequestParam(defaultValue = "daily") String name) {
        return reportService.build(name);
    }
}

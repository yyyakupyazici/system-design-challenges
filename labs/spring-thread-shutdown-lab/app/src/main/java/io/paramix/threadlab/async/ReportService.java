package io.paramix.threadlab.async;

import io.paramix.threadlab.web.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * {@code @Async} örneği. {@code CompletableFuture} döndürür: {@code void} dönen bir {@code @Async} metodun
 * hatası çağırana hiç ulaşmaz. Aynı sınıfın içinden {@code this.build(...)} diye çağrılırsa proxy atlanır ve
 * metot senkron çalışır.
 */
@Service
public class ReportService {

    @Async
    public CompletableFuture<ReportResult> build(String name) {
        return CompletableFuture.completedFuture(new ReportResult(
                name, Thread.currentThread().getName(), MDC.get(RequestIdFilter.MDC_KEY)));
    }

    public record ReportResult(String name, String thread, String requestId) {
    }
}

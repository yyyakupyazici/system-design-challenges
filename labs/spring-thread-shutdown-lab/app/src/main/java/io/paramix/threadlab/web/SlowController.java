package io.paramix.threadlab.web;

import io.paramix.threadlab.lifecycle.ShutdownJournal;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/** {@code GET /api/slow?ms=3000}: graceful shutdown'ı denemek için uzun süren bir istek. */
@Validated
@RestController
public class SlowController {

    @GetMapping("/api/slow")
    public Map<String, Object> slow(@RequestParam(defaultValue = "3000") @Min(0) @Max(60_000) long ms) {
        ShutdownJournal.record("slow request started");
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // sinyali koru, isteği bırak
            ShutdownJournal.record("slow request interrupted");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "interrupted");
        }
        ShutdownJournal.record("slow request finished");
        return Map.of("sleptMs", ms, "thread", Thread.currentThread().getName());
    }
}

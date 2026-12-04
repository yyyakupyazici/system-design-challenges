package lab.platform.trade;

import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TradeController {

    private static final Logger log = LoggerFactory.getLogger(TradeController.class);
    private static final String[] ASSETS = {"BTC", "ETH", "XAU", "USDT"};

    private final TradeService trades;
    private final MeterRegistry registry;

    public TradeController(TradeService trades, MeterRegistry registry) {
        this.trades = trades;
        this.registry = registry;
    }

    @PostMapping("/trades")
    public ResponseEntity<?> create(@RequestBody TradeRequest req) {
        return run(req);
    }

    /** Yük üreteci bu ucu çağırır: rastgele iki müşteri arasında küçük bir işlem. */
    @PostMapping("/trades/random")
    public ResponseEntity<?> random() {
        var r = ThreadLocalRandom.current();
        long buyer = r.nextLong(1, 1001);
        long seller;
        do {
            seller = r.nextLong(1, 1001);
        } while (seller == buyer);
        var req = new TradeRequest(buyer, seller, ASSETS[r.nextInt(ASSETS.length)],
                BigDecimal.valueOf(r.nextInt(1, 10)), BigDecimal.valueOf(r.nextInt(10, 500)));
        return run(req);
    }

    private ResponseEntity<?> run(TradeRequest req) {
        try {
            var result = trades.execute(req);
            registry.counter("trade_requests", "result", "ok").increment();
            return ResponseEntity.ok(result);
        } catch (TradeRejectedException e) {
            registry.counter("trade_requests", "result", e.reason()).increment();
            log.warn("trade reddedildi reason={} {}", e.reason(), e.getMessage());
            return ResponseEntity.unprocessableEntity().body(Map.of("reason", e.reason(), "message", e.getMessage()));
        }
    }
}

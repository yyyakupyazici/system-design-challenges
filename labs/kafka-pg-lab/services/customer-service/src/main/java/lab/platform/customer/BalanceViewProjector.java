package lab.platform.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * digitalasset-wallet topic'ini okuyup backoffice için bakiye görünümünü (read model) günceller.
 * Bu topic'te sistem komisyon cüzdanı her işlemde olay ürettiği için bir partition sıcaktır.
 */
@Component
public class BalanceViewProjector {

    private static final Logger log = LoggerFactory.getLogger(BalanceViewProjector.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final long extraDelayMs;
    private final Counter applied;
    private final Counter duplicate;

    public BalanceViewProjector(JdbcTemplate jdbc, ObjectMapper mapper, MeterRegistry registry,
                                @Value("${lab.consumer.extra-delay-ms:0}") long extraDelayMs) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.extraDelayMs = extraDelayMs;
        this.applied = Counter.builder("projection_events").tag("result", "applied").register(registry);
        this.duplicate = Counter.builder("projection_events").tag("result", "duplicate").register(registry);
    }

    @KafkaListener(topics = "digitalasset-wallet")
    @Transactional
    public void on(ConsumerRecord<String, String> record) throws Exception {
        JsonNode event = mapper.readTree(record.value());
        UUID eventId = UUID.fromString(event.get("eventId").asText());

        // Aynı olay ikinci kez gelirse (rebalance, retry) hiçbir şey yapma: idempotent consumer
        int fresh = jdbc.update("INSERT INTO processed_event(event_id) VALUES (?) ON CONFLICT DO NOTHING", eventId);
        if (fresh == 0) {
            duplicate.increment();
            log.info("tekrar gelen olay atlandı eventId={} partition={}", eventId, record.partition());
            return;
        }

        if (extraDelayMs > 0) {
            Thread.sleep(extraDelayMs);   // yavaş bir bağımlılığı (bildirim, rapor DB'si...) taklit eder
        }

        jdbc.update("""
                INSERT INTO balance_view(wallet_id, customer_id, currency, amount, updated_at)
                VALUES (?, ?, ?, ?, now())
                ON CONFLICT (wallet_id) DO UPDATE SET amount = EXCLUDED.amount, updated_at = now()
                """,
                event.get("walletId").asLong(), event.get("customerId").asLong(),
                event.get("currency").asText(), new BigDecimal(event.get("balance").asText()));
        applied.increment();
        log.debug("bakiye görünümü güncellendi walletId={} partition={} offset={}",
                event.get("walletId").asLong(), record.partition(), record.offset());
    }
}

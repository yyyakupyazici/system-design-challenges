package lab.platform.wallet;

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
 * TradeExecuted olayını alıp para hareketini yapar. Tek transaction içinde:
 * alıcıdan (tutar + komisyon) düş, satıcıya tutarı ekle, SİSTEM KOMİSYON cüzdanına komisyonu ekle,
 * her değişen cüzdan için outbox'a WalletBalanceChanged yaz.
 *
 * Komisyon cüzdanı her işlemde güncellenir: hem DB'de sıcak satır (kilit yarışı) hem de
 * Kafka'da sıcak key (aggregateid = cüzdan id) olur. UAT'taki %88'lik partition'ın birebir kopyası.
 */
@Component
public class TradeSettlementListener {

    static final long COMMISSION_CUSTOMER_ID = 0L;
    private static final Logger log = LoggerFactory.getLogger(TradeSettlementListener.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final long extraDelayMs;
    private final Counter settled;
    private final Counter duplicate;
    private final Counter rejected;

    public TradeSettlementListener(JdbcTemplate jdbc, ObjectMapper mapper, MeterRegistry registry,
                                   @Value("${lab.consumer.extra-delay-ms:0}") long extraDelayMs) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.extraDelayMs = extraDelayMs;
        this.settled = Counter.builder("settlements").tag("result", "settled").register(registry);
        this.duplicate = Counter.builder("settlements").tag("result", "duplicate").register(registry);
        this.rejected = Counter.builder("settlements").tag("result", "insufficient_funds").register(registry);
    }

    @KafkaListener(topics = "digitalasset-trade")
    @Transactional
    public void on(ConsumerRecord<String, String> record) throws Exception {
        JsonNode trade = mapper.readTree(record.value());
        UUID eventId = UUID.fromString(trade.get("eventId").asText());

        if (jdbc.update("INSERT INTO processed_event(event_id) VALUES (?) ON CONFLICT DO NOTHING", eventId) == 0) {
            duplicate.increment();
            log.info("tekrar gelen trade olayı atlandı eventId={}", eventId);
            return;
        }

        String currency = trade.get("currency").asText();
        BigDecimal amount = new BigDecimal(trade.get("amount").asText());
        BigDecimal commission = new BigDecimal(trade.get("commission").asText());
        long buyer = trade.get("buyerId").asLong();
        long seller = trade.get("sellerId").asLong();

        // Dikkat: kilit sırası alıcı → satıcı. A→B ve B→A işlemleri aynı anda gelirse deadlock olabilir (Modül 2'de ölçeceğiz).
        // Sıcak komisyon satırı en sona bırakıldı ki kilidi olabildiğince kısa tutulsun.
        BigDecimal buyerDebit = amount.add(commission);
        Long buyerWallet = debit(buyer, currency, buyerDebit);
        if (buyerWallet == null) {
            rejected.increment();
            log.warn("yetersiz bakiye tradeId={} buyer={} tutar={}", trade.get("tradeId").asText(), buyer, buyerDebit);
            return;
        }
        long sellerWallet = credit(seller, currency, amount);

        if (extraDelayMs > 0) {
            Thread.sleep(extraDelayMs);
        }

        // SICAK SATIR: tüm işlemler aynı satırı günceller, satır kilidi transaction sonuna kadar tutulur
        long commissionWallet = credit(COMMISSION_CUSTOMER_ID, currency, commission);

        for (long walletId : new long[] {buyerWallet, sellerWallet, commissionWallet}) {
            writeBalanceChanged(walletId, eventId);
        }
        settled.increment();
        log.debug("trade uzlaştı tradeId={} partition={} offset={}",
                trade.get("tradeId").asText(), record.partition(), record.offset());
    }

    private Long debit(long customerId, String currency, BigDecimal amount) {
        var ids = jdbc.queryForList("""
                UPDATE wallet SET balance = balance - ?, version = version + 1
                WHERE customer_id = ? AND currency = ? AND balance >= ?
                RETURNING id
                """, Long.class, amount, customerId, currency, amount);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private long credit(long customerId, String currency, BigDecimal amount) {
        return jdbc.queryForObject("""
                UPDATE wallet SET balance = balance + ?, version = version + 1
                WHERE customer_id = ? AND currency = ?
                RETURNING id
                """, Long.class, amount, customerId, currency);
    }

    private void writeBalanceChanged(long walletId, UUID causationId) throws Exception {
        var row = jdbc.queryForMap("SELECT id, customer_id, currency, balance, version FROM wallet WHERE id = ?", walletId);
        UUID eventId = UUID.randomUUID();
        var payload = mapper.createObjectNode()
                .put("eventId", eventId.toString())
                .put("causationId", causationId.toString())
                .put("walletId", walletId)
                .put("customerId", ((Number) row.get("customer_id")).longValue())
                .put("currency", (String) row.get("currency"))
                .put("balance", ((BigDecimal) row.get("balance")).toPlainString())
                .put("version", ((Number) row.get("version")).longValue());
        jdbc.update("""
                INSERT INTO outbox(id, aggregatetype, aggregateid, type, payload)
                VALUES (?, 'wallet', ?, 'WalletBalanceChanged', ?::jsonb)
                """, eventId, String.valueOf(walletId), mapper.writeValueAsString(payload));
    }
}

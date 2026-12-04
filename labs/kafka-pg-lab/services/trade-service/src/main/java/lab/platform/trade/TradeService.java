package lab.platform.trade;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.grpc.StatusRuntimeException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lab.platform.grpc.CustomerServiceGrpc;
import lab.platform.grpc.GetBalanceRequest;
import lab.platform.grpc.GetCustomerRequest;
import lab.platform.grpc.WalletServiceGrpc;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TradeService {

    static final String CURRENCY = "TRY";
    static final BigDecimal COMMISSION_RATE = new BigDecimal("0.002");   // binde 2
    private static final Logger log = LoggerFactory.getLogger(TradeService.class);

    @GrpcClient("customer")
    private CustomerServiceGrpc.CustomerServiceBlockingStub customers;

    @GrpcClient("wallet")
    private WalletServiceGrpc.WalletServiceBlockingStub wallets;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;

    public TradeService(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.mapper = mapper;
    }

    public Map<String, Object> execute(TradeRequest req) {
        if (req.buyerId() == req.sellerId()) {
            throw new TradeRejectedException("same_party", "alıcı ve satıcı aynı olamaz");
        }
        BigDecimal amount = req.quantity().multiply(req.price()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal commission = amount.multiply(COMMISSION_RATE).setScale(2, RoundingMode.HALF_UP);

        // 1) Senkron doğrulamalar (gRPC). Ağ çağrıları transaction DIŞINDA: DB bağlantısını boşuna tutmayalım.
        try {
            for (long id : new long[] {req.buyerId(), req.sellerId()}) {
                var c = customers.withDeadlineAfter(2, TimeUnit.SECONDS)
                        .getCustomer(GetCustomerRequest.newBuilder().setCustomerId(id).build());
                if (!"ACTIVE".equals(c.getStatus())) {
                    throw new TradeRejectedException("customer_blocked", "müşteri aktif değil: " + id);
                }
            }
            var balance = wallets.withDeadlineAfter(2, TimeUnit.SECONDS)
                    .getBalance(GetBalanceRequest.newBuilder().setCustomerId(req.buyerId()).setCurrency(CURRENCY).build());
            if (new BigDecimal(balance.getAmount()).compareTo(amount.add(commission)) < 0) {
                throw new TradeRejectedException("insufficient_funds", "yetersiz bakiye: " + req.buyerId());
            }
        } catch (StatusRuntimeException e) {
            throw new TradeRejectedException("grpc_" + e.getStatus().getCode().name().toLowerCase(), e.getMessage());
        }

        // 2) Trade + outbox TEK transaction'da: ya ikisi de yazılır ya hiçbiri (outbox pattern)
        UUID tradeId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                    INSERT INTO trade(id, buyer_id, seller_id, asset, quantity, price, amount, commission)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, tradeId, req.buyerId(), req.sellerId(), req.asset(), req.quantity(), req.price(), amount, commission);
            var payload = mapper.createObjectNode()
                    .put("eventId", eventId.toString())
                    .put("tradeId", tradeId.toString())
                    .put("buyerId", req.buyerId())
                    .put("sellerId", req.sellerId())
                    .put("asset", req.asset())
                    .put("currency", CURRENCY)
                    .put("amount", amount.toPlainString())
                    .put("commission", commission.toPlainString());
            try {
                jdbc.update("""
                        INSERT INTO outbox(id, aggregatetype, aggregateid, type, payload)
                        VALUES (?, 'trade', ?, 'TradeExecuted', ?::jsonb)
                        """, eventId, tradeId.toString(), mapper.writeValueAsString(payload));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        });
        log.info("trade oluşturuldu tradeId={} buyer={} seller={} amount={}", tradeId, req.buyerId(), req.sellerId(), amount);
        return Map.of("tradeId", tradeId, "amount", amount, "commission", commission);
    }
}

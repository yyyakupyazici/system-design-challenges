package lab.platform.wallet;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lab.platform.grpc.Balance;
import lab.platform.grpc.GetBalanceRequest;
import lab.platform.grpc.WalletServiceGrpc;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.jdbc.core.JdbcTemplate;

/** trade-service işlemden önce alıcının bakiyesini buradan sorar (gRPC, senkron). */
@GrpcService
public class WalletGrpcService extends WalletServiceGrpc.WalletServiceImplBase {

    private final JdbcTemplate jdbc;

    public WalletGrpcService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void getBalance(GetBalanceRequest request, StreamObserver<Balance> response) {
        var found = jdbc.query("SELECT balance FROM wallet WHERE customer_id = ? AND currency = ?",
                (rs, i) -> rs.getBigDecimal("balance"),
                request.getCustomerId(), request.getCurrency());
        if (found.isEmpty()) {
            response.onError(Status.NOT_FOUND.withDescription("cüzdan yok").asRuntimeException());
            return;
        }
        response.onNext(Balance.newBuilder()
                .setCustomerId(request.getCustomerId())
                .setCurrency(request.getCurrency())
                .setAmount(found.getFirst().toPlainString())
                .build());
        response.onCompleted();
    }
}

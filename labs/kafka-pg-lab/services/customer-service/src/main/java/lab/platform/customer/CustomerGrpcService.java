package lab.platform.customer;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lab.platform.grpc.Customer;
import lab.platform.grpc.CustomerServiceGrpc;
import lab.platform.grpc.GetCustomerRequest;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.jdbc.core.JdbcTemplate;

/** trade-service her işlemde alıcı ve satıcıyı buradan doğrular (gRPC, senkron). */
@GrpcService
public class CustomerGrpcService extends CustomerServiceGrpc.CustomerServiceImplBase {

    private final JdbcTemplate jdbc;

    public CustomerGrpcService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void getCustomer(GetCustomerRequest request, StreamObserver<Customer> response) {
        var found = jdbc.query("SELECT id, name, status FROM customer WHERE id = ?",
                (rs, i) -> Customer.newBuilder()
                        .setId(rs.getLong("id"))
                        .setName(rs.getString("name"))
                        .setStatus(rs.getString("status"))
                        .build(),
                request.getCustomerId());
        if (found.isEmpty()) {
            response.onError(Status.NOT_FOUND.withDescription("müşteri yok: " + request.getCustomerId()).asRuntimeException());
            return;
        }
        response.onNext(found.getFirst());
        response.onCompleted();
    }
}

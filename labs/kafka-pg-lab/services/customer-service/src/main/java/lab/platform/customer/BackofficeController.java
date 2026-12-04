package lab.platform.customer;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Backoffice'in okuduğu uç: müşterinin cüzdan bakiyeleri (read model'den). */
@RestController
public class BackofficeController {

    private final JdbcTemplate jdbc;

    public BackofficeController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/customers/{id}/balances")
    public List<Map<String, Object>> balances(@PathVariable long id) {
        return jdbc.queryForList(
                "SELECT wallet_id, currency, amount, updated_at FROM balance_view WHERE customer_id = ? ORDER BY wallet_id", id);
    }
}

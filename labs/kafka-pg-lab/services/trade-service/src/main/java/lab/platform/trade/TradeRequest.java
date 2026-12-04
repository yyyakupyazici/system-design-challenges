package lab.platform.trade;

import java.math.BigDecimal;

public record TradeRequest(long buyerId, long sellerId, String asset, BigDecimal quantity, BigDecimal price) {
}

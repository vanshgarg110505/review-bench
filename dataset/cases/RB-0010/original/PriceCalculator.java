package com.acme.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class PriceCalculator {
    private static final BigDecimal BULK_FACTOR = new BigDecimal("0.90");

    public BigDecimal finalPrice(BigDecimal subtotal, int quantity, BigDecimal couponAmount) {
        BigDecimal price = subtotal;
        if (quantity >= 10) {
            price = price.multiply(BULK_FACTOR);
        }
        price = price.subtract(couponAmount).max(BigDecimal.ZERO);
        return price.setScale(2, RoundingMode.HALF_UP);
    }
}

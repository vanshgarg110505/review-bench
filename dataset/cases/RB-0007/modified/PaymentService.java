package com.acme.payments;

import java.math.BigDecimal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final PaymentGateway gateway;
    private final OrderRepository orders;

    public PaymentService(PaymentGateway gateway, OrderRepository orders) {
        this.gateway = gateway;
        this.orders = orders;
    }

    public boolean charge(String orderId, BigDecimal amount) {
        try {
            gateway.charge(orderId, amount);
            orders.markPaid(orderId);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}

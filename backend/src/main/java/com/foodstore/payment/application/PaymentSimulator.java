package com.foodstore.payment.application;

import com.foodstore.payment.application.PaymentGateway.ProviderPayment;

/** Implemented only by the mock gateway (dev/test): lets a developer "pay" without Razorpay. */
public interface PaymentSimulator {

    /**
     * @param status      Razorpay payment status to simulate: captured, authorized or failed
     * @param amountPaise null = the provider order's amount
     * @throws IllegalArgumentException for an unknown provider order
     */
    ProviderPayment simulatePayment(String providerOrderId, String status, Long amountPaise);
}

package com.example.ecommerce_api.service.inf;

import java.util.Optional;

public interface RazorpayGatewayClient {

    RazorpayOrderResult createOrder(long amountInPaise, String currency, String receipt);

    Optional<RazorpayPaymentDetails> fetchPaymentDetails(String razorpayPaymentId);

    record RazorpayOrderResult(String razorpayOrderId, long amountInPaise, String currency, String status) {}

    record RazorpayPaymentDetails(String paymentId, String orderId, String status, String method) {}
}

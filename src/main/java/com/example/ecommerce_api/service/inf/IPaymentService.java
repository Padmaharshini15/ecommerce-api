package com.example.ecommerce_api.service.inf;

import com.example.ecommerce_api.model.dto.request.CreatePaymentOrderRequest;
import com.example.ecommerce_api.model.dto.request.PaymentFailureRequest;
import com.example.ecommerce_api.model.dto.request.VerifyPaymentRequest;
import com.example.ecommerce_api.model.dto.response.PaymentOrderResponse;
import com.example.ecommerce_api.model.dto.response.PaymentVerificationResponse;

import java.util.Map;

public interface IPaymentService {

    PaymentOrderResponse createPaymentOrder(CreatePaymentOrderRequest request);

    PaymentVerificationResponse verifyPayment(VerifyPaymentRequest request);

    PaymentVerificationResponse markPaymentFailed(PaymentFailureRequest request);

    PaymentVerificationResponse markPaymentCancelled(PaymentFailureRequest request);

    Map<String, Object> handleWebhook(String rawPayload, String signatureHeader, String eventIdHeader);
}

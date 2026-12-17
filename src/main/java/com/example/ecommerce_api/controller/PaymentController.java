package com.example.ecommerce_api.controller;

import com.example.ecommerce_api.model.dto.request.CreatePaymentOrderRequest;
import com.example.ecommerce_api.model.dto.request.PaymentFailureRequest;
import com.example.ecommerce_api.model.dto.request.VerifyPaymentRequest;
import com.example.ecommerce_api.model.dto.response.PaymentOrderResponse;
import com.example.ecommerce_api.model.dto.response.PaymentVerificationResponse;
import com.example.ecommerce_api.service.inf.IPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/payment")
@Tag(name = "Payment APIs", description = "Razorpay Order Creation, Verification, Failure/Cancel & Webhook APIs")
public class PaymentController {

    private final IPaymentService paymentService;

    @Operation(summary = "Create Razorpay Order from active Cart or retry pending Order")
    @PostMapping("/create-order")
    public ResponseEntity<PaymentOrderResponse> createPaymentOrder(
            @RequestBody(required = false) CreatePaymentOrderRequest request
    ) {
        return ResponseEntity.ok(paymentService.createPaymentOrder(request));
    }

    @Operation(summary = "Verify Razorpay Payment Signature and confirm Order")
    @PostMapping("/verify")
    public ResponseEntity<PaymentVerificationResponse> verifyPayment(
            @Valid @RequestBody VerifyPaymentRequest request
    ) {
        return ResponseEntity.ok(paymentService.verifyPayment(request));
    }

    @Operation(summary = "Record Failed Razorpay Payment Attempt")
    @PostMapping("/failure")
    public ResponseEntity<PaymentVerificationResponse> markPaymentFailed(
            @Valid @RequestBody PaymentFailureRequest request
    ) {
        return ResponseEntity.ok(paymentService.markPaymentFailed(request));
    }

    @Operation(summary = "Record Cancelled Razorpay Checkout Attempt")
    @PostMapping("/cancel")
    public ResponseEntity<PaymentVerificationResponse> markPaymentCancelled(
            @Valid @RequestBody PaymentFailureRequest request
    ) {
        return ResponseEntity.ok(paymentService.markPaymentCancelled(request));
    }

    @Operation(summary = "Handle Razorpay Payment Webhook")
    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestBody(required = false) String rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId
    ) {
        return ResponseEntity.ok(paymentService.handleWebhook(rawPayload, signature, eventId));
    }
}

package com.example.ecommerce_api.model.dto.response;

import com.example.ecommerce_api.model.enums.OrderStatus;
import com.example.ecommerce_api.model.enums.PaymentStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentVerificationResponse {
    private boolean verified;
    private String message;
    private Long orderId;
    private OrderStatus orderStatus;
    private PaymentStatus paymentStatus;
    private String paymentMethod;
    private String razorpayOrderId;
    private String razorpayPaymentId;
}

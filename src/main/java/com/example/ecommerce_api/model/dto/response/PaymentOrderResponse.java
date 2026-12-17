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
public class PaymentOrderResponse {
    private Long orderId;
    private String razorpayOrderId;
    private Long amountInPaise;
    private Double amount;
    private String currency;
    private String keyId;
    private OrderStatus orderStatus;
    private PaymentStatus paymentStatus;
    private String customerName;
    private String customerEmail;
}

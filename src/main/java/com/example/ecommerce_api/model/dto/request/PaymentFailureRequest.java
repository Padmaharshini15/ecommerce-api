package com.example.ecommerce_api.model.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PaymentFailureRequest {

    @NotBlank(message = "Razorpay order ID is required")
    private String razorpayOrderId;

    private String reason;
}

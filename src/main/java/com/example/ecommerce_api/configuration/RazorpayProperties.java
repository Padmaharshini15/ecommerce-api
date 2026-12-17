package com.example.ecommerce_api.configuration;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Getter
@Setter
public class RazorpayProperties {

    @Value("${razorpay.key.id:}")
    private String keyId;

    @Value("${razorpay.key.secret:}")
    private String keySecret;

    @Value("${razorpay.webhook.secret:}")
    private String webhookSecret;

    public String trimmedKeyId() {
        return keyId == null ? "" : keyId.trim();
    }

    public String trimmedKeySecret() {
        return keySecret == null ? "" : keySecret.trim();
    }

    public String trimmedWebhookSecret() {
        return webhookSecret == null ? "" : webhookSecret.trim();
    }

    public boolean isCheckoutConfigured() {
        return !trimmedKeyId().isEmpty() && !trimmedKeySecret().isEmpty();
    }

    public boolean isWebhookConfigured() {
        return !trimmedWebhookSecret().isEmpty();
    }
}

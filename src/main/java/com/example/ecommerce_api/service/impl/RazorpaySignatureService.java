package com.example.ecommerce_api.service.impl;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class RazorpaySignatureService {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public String generateCheckoutSignature(String razorpayOrderId, String razorpayPaymentId, String keySecret) {
        if (razorpayOrderId == null || razorpayPaymentId == null || keySecret == null) {
            throw new IllegalArgumentException("Signature inputs must not be null");
        }
        String payload = razorpayOrderId + "|" + razorpayPaymentId;
        return hmacSha256Hex(payload, keySecret);
    }

    public boolean verifyCheckoutSignature(
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature,
            String keySecret
    ) {
        if (isBlank(razorpayOrderId) || isBlank(razorpayPaymentId) || isBlank(razorpaySignature) || isBlank(keySecret)) {
            return false;
        }
        String expected = generateCheckoutSignature(razorpayOrderId.trim(), razorpayPaymentId.trim(), keySecret.trim());
        return constantTimeEquals(expected, razorpaySignature.trim().toLowerCase());
    }

    public String generateWebhookSignature(String rawPayload, String webhookSecret) {
        if (rawPayload == null || webhookSecret == null) {
            throw new IllegalArgumentException("Webhook payload and secret must not be null");
        }
        return hmacSha256Hex(rawPayload, webhookSecret);
    }

    public boolean verifyWebhookSignature(String rawPayload, String signatureHeader, String webhookSecret) {
        if (rawPayload == null || isBlank(signatureHeader) || isBlank(webhookSecret)) {
            return false;
        }
        String expected = generateWebhookSignature(rawPayload, webhookSecret.trim());
        return constantTimeEquals(expected, signatureHeader.trim().toLowerCase());
    }

    public String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute SHA-256 digest", ex);
        }
    }

    private String hmacSha256Hex(String data, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec secretKeySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            mac.init(secretKeySpec);
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    private boolean constantTimeEquals(String expectedHex, String providedHex) {
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                providedHex.getBytes(StandardCharsets.UTF_8)
        );
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}

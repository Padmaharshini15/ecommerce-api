package com.example.ecommerce_api.service.impl;

import com.example.ecommerce_api.configuration.RazorpayProperties;
import com.example.ecommerce_api.exception.BadRequestException;
import com.example.ecommerce_api.service.inf.RazorpayGatewayClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class RazorpayHttpGatewayClient implements RazorpayGatewayClient {

    private static final String RAZORPAY_ORDERS_URL = "https://api.razorpay.com/v1/orders";
    private static final String RAZORPAY_PAYMENTS_URL = "https://api.razorpay.com/v1/payments/";

    private final RazorpayProperties razorpayProperties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    @Override
    public RazorpayOrderResult createOrder(long amountInPaise, String currency, String receipt) {
        if (!razorpayProperties.isCheckoutConfigured()) {
            throw new BadRequestException("Razorpay credentials are not configured on the server.");
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("amount", amountInPaise);
            payload.put("currency", currency);
            payload.put("receipt", receipt);
            payload.put("payment_capture", 1);

            String requestBody = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(RAZORPAY_ORDERS_URL))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", basicAuthHeader())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode json = objectMapper.readTree(response.body());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String description = json.path("error").path("description").asString("");
                log.error("Razorpay order creation failed with status {}: {}", response.statusCode(), response.body());
                throw new BadRequestException(description.isBlank()
                        ? "Failed to create Razorpay payment order."
                        : "Razorpay error: " + description);
            }

            return new RazorpayOrderResult(
                    json.path("id").asString(""),
                    json.path("amount").asLong(amountInPaise),
                    json.path("currency").asString(currency),
                    json.path("status").asString("created")
            );
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Error communicating with Razorpay Orders API", ex);
            throw new IllegalStateException("Unable to communicate with Razorpay gateway.", ex);
        }
    }

    @Override
    public Optional<RazorpayPaymentDetails> fetchPaymentDetails(String razorpayPaymentId) {
        if (!razorpayProperties.isCheckoutConfigured() || razorpayPaymentId == null || razorpayPaymentId.isBlank()) {
            return Optional.empty();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(RAZORPAY_PAYMENTS_URL + razorpayPaymentId.trim()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", basicAuthHeader())
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return Optional.empty();
            }

            JsonNode json = objectMapper.readTree(response.body());
            return Optional.of(new RazorpayPaymentDetails(
                    json.path("id").asString(""),
                    json.path("order_id").asString(""),
                    json.path("status").asString(""),
                    json.path("method").asString("")
            ));
        } catch (Exception ex) {
            log.warn("Unable to fetch Razorpay payment details for {}", razorpayPaymentId, ex);
            return Optional.empty();
        }
    }

    private String basicAuthHeader() {
        String credentials = razorpayProperties.trimmedKeyId() + ":" + razorpayProperties.trimmedKeySecret();
        String encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        return "Basic " + encoded;
    }
}

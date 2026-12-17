package com.example.ecommerce_api.service.impl;

import com.example.ecommerce_api.configuration.RazorpayProperties;
import com.example.ecommerce_api.exception.BadRequestException;
import com.example.ecommerce_api.exception.ResourceNotFoundException;
import com.example.ecommerce_api.exception.UnauthorizedException;
import com.example.ecommerce_api.model.*;
import com.example.ecommerce_api.model.dto.request.CreatePaymentOrderRequest;
import com.example.ecommerce_api.model.dto.request.PaymentFailureRequest;
import com.example.ecommerce_api.model.dto.request.VerifyPaymentRequest;
import com.example.ecommerce_api.model.dto.response.PaymentOrderResponse;
import com.example.ecommerce_api.model.dto.response.PaymentVerificationResponse;
import com.example.ecommerce_api.model.enums.OrderStatus;
import com.example.ecommerce_api.model.enums.PaymentStatus;
import com.example.ecommerce_api.repository.*;
import com.example.ecommerce_api.service.inf.IPaymentService;
import com.example.ecommerce_api.service.inf.IUserService;
import com.example.ecommerce_api.service.inf.RazorpayGatewayClient;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentServiceImpl implements IPaymentService {

    private static final String CURRENCY_INR = "INR";

    private final IUserService userService;
    private final OrderRepository orderRepository;
    private final CartRepository cartRepository;
    private final ProductRepository productRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentWebhookEventRepository webhookEventRepository;
    private final RazorpayProperties razorpayProperties;
    private final RazorpayGatewayClient razorpayGatewayClient;
    private final RazorpaySignatureService signatureService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional
    public PaymentOrderResponse createPaymentOrder(CreatePaymentOrderRequest request) {
        if (!razorpayProperties.isCheckoutConfigured()) {
            throw new BadRequestException("Razorpay credentials are not configured on the server.");
        }

        User currentUser = userService.getCurrentUser();
        Order targetOrder = request != null && request.getOrderId() != null
                ? prepareExistingOrderForRetry(currentUser, request)
                : prepareOrderFromCart(currentUser, request);

        long amountInPaise = toPaise(targetOrder.getTotalAmount());
        if (amountInPaise < 100) {
            throw new BadRequestException("Order total must be at least 1 INR to pay online.");
        }

        List<Payment> existingPayments = paymentRepository.findByOrderIdOrderByCreatedAtDesc(targetOrder.getId());
        if (existingPayments.stream().anyMatch(p -> p.getStatus() == PaymentStatus.PAID)) {
            throw new BadRequestException("Order is already paid.");
        }

        Optional<Payment> reusablePayment = existingPayments.stream()
                .filter(p -> (p.getStatus() == PaymentStatus.CREATED || p.getStatus() == PaymentStatus.PENDING)
                        && Objects.equals(p.getAmountInPaise(), amountInPaise))
                .findFirst();

        if (reusablePayment.isPresent()) {
            return buildPaymentOrderResponse(targetOrder, reusablePayment.get(), currentUser);
        }

        for (Payment stale : existingPayments) {
            if (stale.getStatus() == PaymentStatus.CREATED || stale.getStatus() == PaymentStatus.PENDING) {
                stale.setStatus(PaymentStatus.CANCELLED);
                if (stale.getFailureReason() == null) {
                    stale.setFailureReason("Superseded by newer payment attempt");
                }
                paymentRepository.save(stale);
            }
        }

        String receipt = "order_" + targetOrder.getId() + "_att_" + (existingPayments.size() + 1);
        RazorpayGatewayClient.RazorpayOrderResult gatewayOrder =
                razorpayGatewayClient.createOrder(amountInPaise, CURRENCY_INR, receipt);

        Payment payment = Payment.builder()
                .order(targetOrder)
                .user(currentUser)
                .razorpayOrderId(gatewayOrder.razorpayOrderId())
                .amountInPaise(gatewayOrder.amountInPaise())
                .amount(targetOrder.getTotalAmount())
                .currency(CURRENCY_INR)
                .status(PaymentStatus.CREATED)
                .build();

        Payment savedPayment = paymentRepository.save(payment);
        return buildPaymentOrderResponse(targetOrder, savedPayment, currentUser);
    }

    @Override
    @Transactional
    public PaymentVerificationResponse verifyPayment(VerifyPaymentRequest request) {
        if (!razorpayProperties.isCheckoutConfigured()) {
            throw new BadRequestException("Razorpay credentials are not configured on the server.");
        }

        User currentUser = userService.getCurrentUser();
        Payment payment = paymentRepository.findByRazorpayOrderId(request.getRazorpayOrderId().trim())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment record not found for Razorpay order ID: " + request.getRazorpayOrderId()));

        if (!payment.getUser().getId().equals(currentUser.getId())) {
            throw new UnauthorizedException("You are not authorized to verify this payment.");
        }

        boolean validSignature = signatureService.verifyCheckoutSignature(
                request.getRazorpayOrderId(),
                request.getRazorpayPaymentId(),
                request.getRazorpaySignature(),
                razorpayProperties.trimmedKeySecret()
        );

        if (!validSignature) {
            throw new BadRequestException("Invalid Razorpay payment signature.");
        }

        Order order = payment.getOrder();
        if (payment.getStatus() == PaymentStatus.PAID) {
            if (!Objects.equals(payment.getRazorpayPaymentId(), request.getRazorpayPaymentId().trim())) {
                throw new BadRequestException("Razorpay order is already associated with another verified payment.");
            }
            return PaymentVerificationResponse.builder()
                    .verified(true)
                    .message("Payment already verified.")
                    .orderId(order.getId())
                    .orderStatus(order.getStatus())
                    .paymentStatus(payment.getStatus())
                    .paymentMethod(payment.getPaymentMethod())
                    .razorpayOrderId(payment.getRazorpayOrderId())
                    .razorpayPaymentId(payment.getRazorpayPaymentId())
                    .build();
        }

        String method = resolvePaymentMethod(request.getPaymentMethod(), request.getRazorpayPaymentId());
        completeSuccessfulPayment(payment, request.getRazorpayPaymentId().trim(), request.getRazorpaySignature().trim(), method);

        return PaymentVerificationResponse.builder()
                .verified(true)
                .message("Order placed and payment verified successfully.")
                .orderId(order.getId())
                .orderStatus(order.getStatus())
                .paymentStatus(payment.getStatus())
                .paymentMethod(payment.getPaymentMethod())
                .razorpayOrderId(payment.getRazorpayOrderId())
                .razorpayPaymentId(payment.getRazorpayPaymentId())
                .build();
    }

    @Override
    @Transactional
    public PaymentVerificationResponse markPaymentFailed(PaymentFailureRequest request) {
        return updateNonPaidStatus(request, PaymentStatus.FAILED, "Payment failed.");
    }

    @Override
    @Transactional
    public PaymentVerificationResponse markPaymentCancelled(PaymentFailureRequest request) {
        String reason = request.getReason() == null || request.getReason().isBlank()
                ? "Payment cancelled by customer."
                : request.getReason().trim();
        PaymentFailureRequest normalized = new PaymentFailureRequest(request.getRazorpayOrderId(), reason);
        return updateNonPaidStatus(normalized, PaymentStatus.CANCELLED, "Payment cancelled.");
    }

    @Override
    @Transactional
    public Map<String, Object> handleWebhook(String rawPayload, String signatureHeader, String eventIdHeader) {
        if (!razorpayProperties.isWebhookConfigured()) {
            throw new BadRequestException("Razorpay webhook secret is not configured on the server.");
        }

        if (rawPayload == null || rawPayload.isBlank()) {
            throw new BadRequestException("Webhook payload is empty.");
        }

        if (!signatureService.verifyWebhookSignature(rawPayload, signatureHeader, razorpayProperties.trimmedWebhookSecret())) {
            throw new UnauthorizedException("Invalid Razorpay webhook signature.");
        }

        String eventKey = buildEventKey(rawPayload, eventIdHeader);
        if (webhookEventRepository.existsByEventKey(eventKey)) {
            return Map.of(
                    "status", "ignored",
                    "duplicate", true,
                    "message", "Webhook event already processed."
            );
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawPayload);
        } catch (Exception ex) {
            throw new BadRequestException("Malformed webhook JSON payload.");
        }

        String eventType = root.path("event").asString("");
        JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
        JsonNode orderEntity = root.path("payload").path("order").path("entity");

        String razorpayPaymentId = paymentEntity.path("id").asString("");
        String razorpayOrderId = paymentEntity.path("order_id").asString("");
        if (razorpayOrderId.isBlank()) {
            razorpayOrderId = orderEntity.path("id").asString("");
        }
        String paymentMethod = paymentEntity.path("method").asString("");
        String failureReason = paymentEntity.path("error_description").asString("");
        if (failureReason.isBlank()) {
            failureReason = paymentEntity.path("error_reason").asString("");
        }

        String outcome = "ignored";
        if (!razorpayOrderId.isBlank()) {
            Optional<Payment> paymentOpt = paymentRepository.findByRazorpayOrderId(razorpayOrderId);
            if (paymentOpt.isPresent()) {
                Payment payment = paymentOpt.get();
                if ("payment.captured".equals(eventType) || "order.paid".equals(eventType)) {
                    if (payment.getStatus() != PaymentStatus.PAID) {
                        completeSuccessfulPayment(
                                payment,
                                razorpayPaymentId.isBlank() ? payment.getRazorpayPaymentId() : razorpayPaymentId,
                                payment.getRazorpaySignature(),
                                paymentMethod.isBlank() ? payment.getPaymentMethod() : paymentMethod
                        );
                        outcome = "captured";
                    } else {
                        boolean updated = false;
                        if (!paymentMethod.isBlank() && (payment.getPaymentMethod() == null || payment.getPaymentMethod().isBlank())) {
                            payment.setPaymentMethod(paymentMethod);
                            updated = true;
                        }
                        if (!razorpayPaymentId.isBlank() && (payment.getRazorpayPaymentId() == null || payment.getRazorpayPaymentId().isBlank())) {
                            payment.setRazorpayPaymentId(razorpayPaymentId);
                            updated = true;
                        }
                        if (updated) {
                            paymentRepository.save(payment);
                        }
                        outcome = "already_paid";
                    }
                } else if ("payment.authorized".equals(eventType)) {
                    if (payment.getStatus() == PaymentStatus.CREATED || payment.getStatus() == PaymentStatus.CANCELLED) {
                        payment.setStatus(PaymentStatus.PENDING);
                        if (!razorpayPaymentId.isBlank()) {
                            payment.setRazorpayPaymentId(razorpayPaymentId);
                        }
                        if (!paymentMethod.isBlank()) {
                            payment.setPaymentMethod(paymentMethod);
                        }
                        paymentRepository.save(payment);
                    }
                    outcome = "authorized";
                } else if ("payment.failed".equals(eventType)) {
                    if (payment.getStatus() != PaymentStatus.PAID) {
                        payment.setStatus(PaymentStatus.FAILED);
                        if (!razorpayPaymentId.isBlank()) {
                            payment.setRazorpayPaymentId(razorpayPaymentId);
                        }
                        if (!paymentMethod.isBlank()) {
                            payment.setPaymentMethod(paymentMethod);
                        }
                        payment.setFailureReason(failureReason.isBlank() ? "Payment failed via Razorpay webhook." : failureReason);
                        paymentRepository.save(payment);
                        outcome = "failed";
                    } else {
                        outcome = "ignored_already_paid";
                    }
                }
            } else {
                log.warn("Webhook {} received for unknown razorpayOrderId {}", eventType, razorpayOrderId);
            }
        }

        PaymentWebhookEvent eventRecord = PaymentWebhookEvent.builder()
                .eventKey(eventKey)
                .eventType(eventType.isBlank() ? "unknown" : eventType)
                .razorpayOrderId(razorpayOrderId.isBlank() ? null : razorpayOrderId)
                .razorpayPaymentId(razorpayPaymentId.isBlank() ? null : razorpayPaymentId)
                .processedAt(LocalDateTime.now())
                .build();
        webhookEventRepository.save(eventRecord);

        return Map.of(
                "status", "processed",
                "duplicate", false,
                "event", eventType,
                "outcome", outcome
        );
    }

    private Order prepareOrderFromCart(User currentUser, CreatePaymentOrderRequest request) {
        String shippingAddress = request != null ? request.getShippingAddress() : null;
        if (shippingAddress == null || shippingAddress.trim().isEmpty()) {
            throw new BadRequestException("Shipping Address is required!");
        }
        String normalizedAddress = shippingAddress.trim();

        Cart cart = cartRepository.findByUserId(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Cart not Found!"));
        if (cart.getItems().isEmpty()) {
            throw new BadRequestException("Cart is Empty!");
        }

        Map<Long, Integer> cartSignature = new LinkedHashMap<>();
        double total = 0.0;
        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();
            if (product.getStockQuantity() == null || product.getStockQuantity() < cartItem.getQuantity()) {
                throw new BadRequestException("There is no enough stock for Product : " + product.getTitle());
            }
            cartSignature.merge(product.getId(), cartItem.getQuantity(), Integer::sum);
            total += product.getPrice() * cartItem.getQuantity();
        }

        List<Order> userOrders = orderRepository.findByUserIdOrderByOrderDateDesc(currentUser.getId());
        for (Order existing : userOrders) {
            if (existing.getStatus() == OrderStatus.PENDING
                    && !Boolean.TRUE.equals(existing.getStockDeducted())
                    && hasMatchingItems(existing, cartSignature)) {
                boolean alreadyPaid = paymentRepository.findByOrderIdOrderByCreatedAtDesc(existing.getId())
                        .stream()
                        .anyMatch(p -> p.getStatus() == PaymentStatus.PAID);
                if (!alreadyPaid) {
                    existing.setShippingAddress(normalizedAddress);
                    refreshOrderPricesFromProducts(existing);
                    return orderRepository.save(existing);
                }
            }
        }

        Order newOrder = Order.builder()
                .user(currentUser)
                .shippingAddress(normalizedAddress)
                .status(OrderStatus.PENDING)
                .stockDeducted(false)
                .totalAmount(0.0)
                .build();

        double computedTotal = 0.0;
        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();
            OrderItem item = OrderItem.builder()
                    .order(newOrder)
                    .product(product)
                    .quantity(cartItem.getQuantity())
                    .priceAtPurchase(product.getPrice())
                    .build();
            newOrder.getItems().add(item);
            computedTotal += product.getPrice() * cartItem.getQuantity();
        }
        newOrder.setTotalAmount(computedTotal);
        return orderRepository.save(newOrder);
    }

    private Order prepareExistingOrderForRetry(User currentUser, CreatePaymentOrderRequest request) {
        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + request.getOrderId()));

        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new UnauthorizedException("You are not authorized to pay for this order.");
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BadRequestException("Only pending orders can be retried for payment.");
        }

        if (order.getItems().isEmpty()) {
            throw new BadRequestException("Order has no items.");
        }

        for (OrderItem item : order.getItems()) {
            Product product = item.getProduct();
            if (product.getStockQuantity() == null || product.getStockQuantity() < item.getQuantity()) {
                throw new BadRequestException("There is no enough stock for Product : " + product.getTitle());
            }
        }

        if (request.getShippingAddress() != null && !request.getShippingAddress().trim().isEmpty()) {
            order.setShippingAddress(request.getShippingAddress().trim());
        }
        refreshOrderPricesFromProducts(order);
        return orderRepository.save(order);
    }

    private void refreshOrderPricesFromProducts(Order order) {
        double total = 0.0;
        for (OrderItem item : order.getItems()) {
            double currentPrice = item.getProduct().getPrice();
            item.setPriceAtPurchase(currentPrice);
            total += currentPrice * item.getQuantity();
        }
        order.setTotalAmount(total);
    }

    private boolean hasMatchingItems(Order order, Map<Long, Integer> cartSignature) {
        Map<Long, Integer> orderSignature = new LinkedHashMap<>();
        for (OrderItem item : order.getItems()) {
            orderSignature.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        return orderSignature.equals(cartSignature);
    }

    private PaymentVerificationResponse updateNonPaidStatus(
            PaymentFailureRequest request,
            PaymentStatus targetStatus,
            String defaultMessage
    ) {
        User currentUser = userService.getCurrentUser();
        Payment payment = paymentRepository.findByRazorpayOrderId(request.getRazorpayOrderId().trim())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment record not found for Razorpay order ID: " + request.getRazorpayOrderId()));

        if (!payment.getUser().getId().equals(currentUser.getId())) {
            throw new UnauthorizedException("You are not authorized to update this payment.");
        }

        Order order = payment.getOrder();
        if (payment.getStatus() == PaymentStatus.PAID) {
            return PaymentVerificationResponse.builder()
                    .verified(true)
                    .message("Payment is already completed.")
                    .orderId(order.getId())
                    .orderStatus(order.getStatus())
                    .paymentStatus(payment.getStatus())
                    .paymentMethod(payment.getPaymentMethod())
                    .razorpayOrderId(payment.getRazorpayOrderId())
                    .razorpayPaymentId(payment.getRazorpayPaymentId())
                    .build();
        }

        payment.setStatus(targetStatus);
        if (request.getReason() != null && !request.getReason().isBlank()) {
            payment.setFailureReason(request.getReason().trim());
        } else if (payment.getFailureReason() == null) {
            payment.setFailureReason(defaultMessage);
        }
        paymentRepository.save(payment);

        return PaymentVerificationResponse.builder()
                .verified(false)
                .message(payment.getFailureReason())
                .orderId(order.getId())
                .orderStatus(order.getStatus())
                .paymentStatus(payment.getStatus())
                .paymentMethod(payment.getPaymentMethod())
                .razorpayOrderId(payment.getRazorpayOrderId())
                .razorpayPaymentId(payment.getRazorpayPaymentId())
                .build();
    }

    private void completeSuccessfulPayment(
            Payment payment,
            String razorpayPaymentId,
            String razorpaySignature,
            String paymentMethod
    ) {
        Order order = payment.getOrder();
        if (!Boolean.TRUE.equals(order.getStockDeducted())) {
            for (OrderItem item : order.getItems()) {
                Product product = item.getProduct();
                if (product.getStockQuantity() == null || product.getStockQuantity() < item.getQuantity()) {
                    throw new BadRequestException("Insufficient stock for Product : " + product.getTitle());
                }
                product.setStockQuantity(product.getStockQuantity() - item.getQuantity());
                productRepository.save(product);
            }
            order.setStockDeducted(true);
        }

        if (order.getStatus() == OrderStatus.PENDING) {
            order.setStatus(OrderStatus.CONFIRMED);
        }
        orderRepository.save(order);

        payment.setStatus(PaymentStatus.PAID);
        payment.setRazorpayPaymentId(razorpayPaymentId);
        if (razorpaySignature != null && !razorpaySignature.isBlank()) {
            payment.setRazorpaySignature(razorpaySignature);
        }
        if (paymentMethod != null && !paymentMethod.isBlank()) {
            payment.setPaymentMethod(paymentMethod);
        }
        payment.setFailureReason(null);
        if (payment.getPaidAt() == null) {
            payment.setPaidAt(LocalDateTime.now());
        }
        paymentRepository.save(payment);

        cartRepository.findByUserId(order.getUser().getId()).ifPresent(cart -> {
            if (!cart.getItems().isEmpty()) {
                cart.getItems().clear();
                cartRepository.save(cart);
            }
        });
    }

    private String resolvePaymentMethod(String suppliedMethod, String razorpayPaymentId) {
        if (suppliedMethod != null && !suppliedMethod.isBlank()) {
            return suppliedMethod.trim();
        }
        Optional<RazorpayGatewayClient.RazorpayPaymentDetails> details =
                razorpayGatewayClient.fetchPaymentDetails(razorpayPaymentId);
        return details.map(RazorpayGatewayClient.RazorpayPaymentDetails::method)
                .filter(m -> m != null && !m.isBlank())
                .orElse(null);
    }

    private PaymentOrderResponse buildPaymentOrderResponse(Order order, Payment payment, User user) {
        String fullName = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return PaymentOrderResponse.builder()
                .orderId(order.getId())
                .razorpayOrderId(payment.getRazorpayOrderId())
                .amountInPaise(payment.getAmountInPaise())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .keyId(razorpayProperties.trimmedKeyId())
                .orderStatus(order.getStatus())
                .paymentStatus(payment.getStatus())
                .customerName(fullName.isEmpty() ? user.getEmail() : fullName)
                .customerEmail(user.getEmail())
                .build();
    }

    private long toPaise(Double amount) {
        if (amount == null || amount <= 0) {
            return 0L;
        }
        return BigDecimal.valueOf(amount)
                .multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private String buildEventKey(String rawPayload, String eventIdHeader) {
        if (eventIdHeader != null && !eventIdHeader.trim().isEmpty()) {
            return "hdr:" + eventIdHeader.trim();
        }
        return "sha256:" + signatureService.sha256Hex(rawPayload);
    }
}

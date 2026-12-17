package com.example.ecommerce_api;

import com.example.ecommerce_api.configuration.RazorpayProperties;
import com.example.ecommerce_api.controller.CartController;
import com.example.ecommerce_api.controller.OrderController;
import com.example.ecommerce_api.controller.PaymentController;
import com.example.ecommerce_api.exception.GlobalExceptionHandler;
import com.example.ecommerce_api.model.*;
import com.example.ecommerce_api.model.enums.OrderStatus;
import com.example.ecommerce_api.model.enums.PaymentStatus;
import com.example.ecommerce_api.model.enums.UserRole;
import com.example.ecommerce_api.repository.*;
import com.example.ecommerce_api.service.impl.CartServiceImpl;
import com.example.ecommerce_api.service.impl.OrderServiceImpl;
import com.example.ecommerce_api.service.impl.PaymentServiceImpl;
import com.example.ecommerce_api.service.impl.RazorpaySignatureService;
import com.example.ecommerce_api.service.inf.IUserService;
import com.example.ecommerce_api.service.inf.RazorpayGatewayClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RazorpayPaymentFlowTest {

    private static final String TEST_KEY_ID = "rzp_test_unit_key_123";
    private static final String TEST_KEY_SECRET = "unit_test_secret_456";
    private static final String TEST_WEBHOOK_SECRET = "unit_webhook_secret_789";

    private MockMvc mockMvc;
    private RazorpaySignatureService signatureService;
    private RazorpayGatewayClient gatewayClient;
    private IUserService userService;

    private Map<Long, Order> orderStore;
    private Map<Long, Payment> paymentStore;
    private Map<Long, Product> productStore;
    private Map<Long, Cart> cartStore;
    private Map<String, PaymentWebhookEvent> webhookStore;

    private User customer;
    private User otherCustomer;
    private User currentUser;
    private Product laptop;
    private Product mouse;
    private Cart customerCart;
    private Cart otherCustomerCart;
    private AtomicInteger razorpayOrderSeq;

    @BeforeEach
    void setUp() {
        orderStore = new LinkedHashMap<>();
        paymentStore = new LinkedHashMap<>();
        productStore = new LinkedHashMap<>();
        cartStore = new LinkedHashMap<>();
        webhookStore = new LinkedHashMap<>();

        AtomicLong orderIdSeq = new AtomicLong(100L);
        AtomicLong orderItemIdSeq = new AtomicLong(200L);
        AtomicLong paymentIdSeq = new AtomicLong(300L);
        AtomicLong webhookIdSeq = new AtomicLong(400L);
        razorpayOrderSeq = new AtomicInteger(1);

        customer = User.builder()
                .id(10L)
                .firstName("Priya")
                .lastName("Kumar")
                .email("priya@example.com")
                .role(UserRole.USER)
                .build();

        otherCustomer = User.builder()
                .id(20L)
                .firstName("Other")
                .lastName("User")
                .email("other@example.com")
                .role(UserRole.USER)
                .build();

        currentUser = customer;

        laptop = Product.builder()
                .id(1L)
                .title("Dell Inspiron 15")
                .brand("Dell")
                .model("Inspiron 15")
                .description("High performance laptop for work")
                .price(499.50)
                .stockQuantity(10)
                .category("Laptop")
                .imageUrl("https://example.com/laptop.jpg")
                .build();

        mouse = Product.builder()
                .id(2L)
                .title("Logitech Mouse")
                .brand("Logitech")
                .model("MX3")
                .description("Wireless ergonomics mouse device")
                .price(1001.00)
                .stockQuantity(5)
                .category("Accessories")
                .imageUrl("https://example.com/mouse.jpg")
                .build();

        productStore.put(laptop.getId(), laptop);
        productStore.put(mouse.getId(), mouse);

        customerCart = Cart.builder().id(50L).user(customer).items(new ArrayList<>()).build();
        customerCart.addItem(CartItem.builder().id(51L).product(laptop).quantity(2).build());
        customerCart.addItem(CartItem.builder().id(52L).product(mouse).quantity(1).build());
        cartStore.put(customer.getId(), customerCart);

        otherCustomerCart = Cart.builder().id(60L).user(otherCustomer).items(new ArrayList<>()).build();
        otherCustomerCart.addItem(CartItem.builder().id(61L).product(laptop).quantity(1).build());
        cartStore.put(otherCustomer.getId(), otherCustomerCart);

        userService = mock(IUserService.class);
        when(userService.getCurrentUser()).thenAnswer(inv -> currentUser);

        OrderRepository orderRepository = mock(OrderRepository.class);
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            if (o.getId() == null) {
                o.setId(orderIdSeq.incrementAndGet());
            }
            if (o.getOrderDate() == null) {
                o.setOrderDate(LocalDateTime.now());
            }
            for (OrderItem item : o.getItems()) {
                if (item.getId() == null) {
                    item.setId(orderItemIdSeq.incrementAndGet());
                }
            }
            orderStore.put(o.getId(), o);
            return o;
        });
        when(orderRepository.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(orderStore.get(inv.getArgument(0))));
        when(orderRepository.findByUserId(anyLong())).thenAnswer(inv -> orderStore.values().stream()
                .filter(o -> o.getUser().getId().equals(inv.getArgument(0)))
                .toList());
        when(orderRepository.findByUserIdOrderByOrderDateDesc(anyLong())).thenAnswer(inv -> orderStore.values().stream()
                .filter(o -> o.getUser().getId().equals(inv.getArgument(0)))
                .sorted(Comparator.comparing(Order::getId).reversed())
                .toList());

        PaymentRepository paymentRepository = mock(PaymentRepository.class);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(paymentIdSeq.incrementAndGet());
            }
            if (p.getCreatedAt() == null) {
                p.setCreatedAt(LocalDateTime.now());
            }
            p.setUpdatedAt(LocalDateTime.now());
            paymentStore.put(p.getId(), p);
            return p;
        });
        when(paymentRepository.findByRazorpayOrderId(anyString())).thenAnswer(inv -> {
            String rzpOrderId = inv.getArgument(0);
            return paymentStore.values().stream()
                    .filter(p -> Objects.equals(p.getRazorpayOrderId(), rzpOrderId))
                    .findFirst();
        });
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(anyLong())).thenAnswer(inv -> {
            Long oid = inv.getArgument(0);
            return paymentStore.values().stream()
                    .filter(p -> Objects.equals(p.getOrder().getId(), oid))
                    .sorted(Comparator.comparing(Payment::getId).reversed())
                    .toList();
        });
        when(paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(anyLong())).thenAnswer(inv -> {
            Long oid = inv.getArgument(0);
            return paymentStore.values().stream()
                    .filter(p -> Objects.equals(p.getOrder().getId(), oid))
                    .max(Comparator.comparing(Payment::getId));
        });

        CartRepository cartRepository = mock(CartRepository.class);
        when(cartRepository.findByUserId(anyLong())).thenAnswer(inv -> Optional.ofNullable(cartStore.get(inv.getArgument(0))));
        when(cartRepository.save(any(Cart.class))).thenAnswer(inv -> {
            Cart c = inv.getArgument(0);
            cartStore.put(c.getUser().getId(), c);
            return c;
        });

        ProductRepository productRepository = mock(ProductRepository.class);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            productStore.put(p.getId(), p);
            return p;
        });

        PaymentWebhookEventRepository webhookEventRepository = mock(PaymentWebhookEventRepository.class);
        when(webhookEventRepository.existsByEventKey(anyString())).thenAnswer(inv -> webhookStore.containsKey(inv.getArgument(0)));
        when(webhookEventRepository.save(any(PaymentWebhookEvent.class))).thenAnswer(inv -> {
            PaymentWebhookEvent evt = inv.getArgument(0);
            if (evt.getId() == null) {
                evt.setId(webhookIdSeq.incrementAndGet());
            }
            webhookStore.put(evt.getEventKey(), evt);
            return evt;
        });

        RazorpayProperties properties = new RazorpayProperties();
        properties.setKeyId(TEST_KEY_ID);
        properties.setKeySecret(TEST_KEY_SECRET);
        properties.setWebhookSecret(TEST_WEBHOOK_SECRET);

        gatewayClient = mock(RazorpayGatewayClient.class);
        when(gatewayClient.createOrder(anyLong(), anyString(), anyString())).thenAnswer(inv -> {
            long paise = inv.getArgument(0);
            String currency = inv.getArgument(1);
            String generatedId = "order_Rzp_" + razorpayOrderSeq.getAndIncrement();
            return new RazorpayGatewayClient.RazorpayOrderResult(generatedId, paise, currency, "created");
        });
        when(gatewayClient.fetchPaymentDetails(anyString())).thenAnswer(inv -> Optional.of(
                new RazorpayGatewayClient.RazorpayPaymentDetails(inv.getArgument(0), "", "captured", "upi")
        ));

        signatureService = new RazorpaySignatureService();

        PaymentServiceImpl paymentService = new PaymentServiceImpl(
                userService,
                orderRepository,
                cartRepository,
                productRepository,
                paymentRepository,
                webhookEventRepository,
                properties,
                gatewayClient,
                signatureService
        );

        OrderServiceImpl orderService = new OrderServiceImpl(
                userService,
                orderRepository,
                cartRepository,
                productRepository,
                paymentRepository
        );

        CartItemRepository cartItemRepository = mock(CartItemRepository.class);
        CartServiceImpl cartService = new CartServiceImpl(
                cartRepository,
                userService,
                productRepository,
                cartItemRepository
        );

        mockMvc = MockMvcBuilders.standaloneSetup(
                        new PaymentController(paymentService),
                        new OrderController(orderService),
                        new CartController(cartService)
                )
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void createOrderCalculatesAmountOnBackendAndPreventsDuplicates() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"123 Main St, Chennai\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(2000.0))
                .andExpect(jsonPath("$.amountInPaise").value(200000))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.keyId").value(TEST_KEY_ID))
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.paymentStatus").value("CREATED"))
                .andExpect(jsonPath("$.razorpayOrderId").value("order_Rzp_1"));

        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"123 Main St, Chennai\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.razorpayOrderId").value("order_Rzp_1"));

        assertEquals(1, orderStore.size());
        assertEquals(1, paymentStore.size());
        assertEquals(2, customerCart.getItems().size());
        assertEquals(10, laptop.getStockQuantity());
        verify(gatewayClient, times(1)).createOrder(200000L, "INR", "order_101_att_1");
    }

    @Test
    void successfulPaymentVerificationUpdatesOrderClearsCartAndIsIdempotent() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"42 Park Ave, Bengaluru\"}"))
                .andExpect(status().isOk());

        String rzpOrderId = "order_Rzp_1";
        String rzpPaymentId = "pay_Success_1";
        String signature = signatureService.generateCheckoutSignature(rzpOrderId, rzpPaymentId, TEST_KEY_SECRET);

        String verifyBody = """
                {
                  "razorpayOrderId": "%s",
                  "razorpayPaymentId": "%s",
                  "razorpaySignature": "%s"
                }
                """.formatted(rzpOrderId, rzpPaymentId, signature);

        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.orderStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.paymentMethod").value("upi"))
                .andExpect(jsonPath("$.razorpayPaymentId").value(rzpPaymentId));

        assertEquals(8, laptop.getStockQuantity());
        assertEquals(4, mouse.getStockQuantity());
        assertTrue(customerCart.getItems().isEmpty());

        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.message").value("Payment already verified."))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));

        assertEquals(8, laptop.getStockQuantity());
        assertEquals(4, mouse.getStockQuantity());

        mockMvc.perform(get("/api/v1/order/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$[0].paymentStatus").value("PAID"))
                .andExpect(jsonPath("$[0].paymentMethod").value("upi"))
                .andExpect(jsonPath("$[0].razorpayPaymentId").value(rzpPaymentId))
                .andExpect(jsonPath("$[0].items[0].productImageUrl").exists());
    }

    @Test
    void invalidSignatureIsRejectedWithoutMarkingPaidOrClearingCart() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"99 Anna Salai, Chennai\"}"))
                .andExpect(status().isOk());

        String verifyBody = """
                {
                  "razorpayOrderId": "order_Rzp_1",
                  "razorpayPaymentId": "pay_Tampered_1",
                  "razorpaySignature": "invalid_signature_hex"
                }
                """;

        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid Razorpay payment signature."));

        Order order = orderStore.values().iterator().next();
        Payment payment = paymentStore.values().iterator().next();
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(PaymentStatus.CREATED, payment.getStatus());
        assertEquals(2, customerCart.getItems().size());
        assertEquals(10, laptop.getStockQuantity());
    }

    @Test
    void failureAndCancellationPreserveCartAndAllowRetryWithoutDuplicateOrders() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"15 MG Road, Pune\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.razorpayOrderId").value("order_Rzp_1"));

        mockMvc.perform(post("/api/v1/payment/failure")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"razorpayOrderId\":\"order_Rzp_1\",\"reason\":\"Card declined\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"));

        assertEquals(2, customerCart.getItems().size());
        assertEquals(10, laptop.getStockQuantity());

        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"15 MG Road, Pune\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(101))
                .andExpect(jsonPath("$.razorpayOrderId").value("order_Rzp_2"));

        assertEquals(1, orderStore.size());

        mockMvc.perform(post("/api/v1/payment/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"razorpayOrderId\":\"order_Rzp_2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.paymentStatus").value("CANCELLED"));

        assertEquals(2, customerCart.getItems().size());

        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":101,\"shippingAddress\":\"15 MG Road, Pune\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(101))
                .andExpect(jsonPath("$.razorpayOrderId").value("order_Rzp_3"));

        String sig = signatureService.generateCheckoutSignature("order_Rzp_3", "pay_RetrySuccess", TEST_KEY_SECRET);
        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "razorpayOrderId": "order_Rzp_3",
                                  "razorpayPaymentId": "pay_RetrySuccess",
                                  "razorpaySignature": "%s"
                                }
                                """.formatted(sig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.orderStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));

        assertEquals(1, orderStore.size());
        assertTrue(customerCart.getItems().isEmpty());
        assertEquals(8, laptop.getStockQuantity());
    }

    @Test
    void webhookVerificationUpdatesOrderIdempotentlyAndRejectsInvalidSignature() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"88 Jubilee Hills, Hyderabad\"}"))
                .andExpect(status().isOk());

        String capturedPayload = """
                {
                  "event": "payment.captured",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_Webhook_1",
                        "order_id": "order_Rzp_1",
                        "method": "card",
                        "status": "captured"
                      }
                    }
                  }
                }
                """;

        mockMvc.perform(post("/api/v1/payment/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "tampered_webhook_sig")
                        .header("X-Razorpay-Event-Id", "evt_invalid_1")
                        .content(capturedPayload))
                .andExpect(status().isUnauthorized());

        Order stillPending = orderStore.values().iterator().next();
        assertEquals(OrderStatus.PENDING, stillPending.getStatus());
        assertEquals(2, customerCart.getItems().size());

        String validWebhookSig = signatureService.generateWebhookSignature(capturedPayload, TEST_WEBHOOK_SECRET);
        mockMvc.perform(post("/api/v1/payment/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", validWebhookSig)
                        .header("X-Razorpay-Event-Id", "evt_captured_1")
                        .content(capturedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("processed"))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.outcome").value("captured"));

        assertEquals(OrderStatus.CONFIRMED, stillPending.getStatus());
        assertEquals(8, laptop.getStockQuantity());
        assertEquals(4, mouse.getStockQuantity());
        assertTrue(customerCart.getItems().isEmpty());

        mockMvc.perform(post("/api/v1/payment/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", validWebhookSig)
                        .header("X-Razorpay-Event-Id", "evt_captured_1")
                        .content(capturedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ignored"))
                .andExpect(jsonPath("$.duplicate").value(true));

        assertEquals(8, laptop.getStockQuantity());

        String lateFailedPayload = """
                {
                  "event": "payment.failed",
                  "payload": {
                    "payment": {
                      "entity": {
                        "id": "pay_Webhook_fail",
                        "order_id": "order_Rzp_1",
                        "error_description": "Late notification"
                      }
                    }
                  }
                }
                """;
        String lateFailedSig = signatureService.generateWebhookSignature(lateFailedPayload, TEST_WEBHOOK_SECRET);
        mockMvc.perform(post("/api/v1/payment/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", lateFailedSig)
                        .header("X-Razorpay-Event-Id", "evt_failed_late")
                        .content(lateFailedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ignored_already_paid"));

        Payment paidPayment = paymentStore.values().iterator().next();
        assertEquals(PaymentStatus.PAID, paidPayment.getStatus());
    }

    @Test
    void otherUsersCannotVerifyOrReadAnotherCustomersOrder() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"10 Boat Club Road, Chennai\"}"))
                .andExpect(status().isOk());

        currentUser = otherCustomer;
        String sig = signatureService.generateCheckoutSignature("order_Rzp_1", "pay_CrossUser", TEST_KEY_SECRET);

        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "razorpayOrderId": "order_Rzp_1",
                                  "razorpayPaymentId": "pay_CrossUser",
                                  "razorpaySignature": "%s"
                                }
                                """.formatted(sig)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/order/101"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void clearCartEndpointClearsOnlyAuthenticatedUsersCartAndIsIdempotentAfterVerify() throws Exception {
        mockMvc.perform(post("/api/v1/payment/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"100 Beach Road, Chennai\"}"))
                .andExpect(status().isOk());

        String sig = signatureService.generateCheckoutSignature("order_Rzp_1", "pay_ClearCart_1", TEST_KEY_SECRET);
        mockMvc.perform(post("/api/v1/payment/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "razorpayOrderId": "order_Rzp_1",
                                  "razorpayPaymentId": "pay_ClearCart_1",
                                  "razorpaySignature": "%s"
                                }
                                """.formatted(sig)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.orderStatus").value("CONFIRMED"));

        mockMvc.perform(delete("/api/v1/cart"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0.0));

        assertTrue(customerCart.getItems().isEmpty());
        assertEquals(1, otherCustomerCart.getItems().size());

        currentUser = otherCustomer;
        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }
}

package com.example.ecommerce_api.service.impl;

import com.example.ecommerce_api.exception.BadRequestException;
import com.example.ecommerce_api.exception.ResourceNotFoundException;
import com.example.ecommerce_api.exception.UnauthorizedException;
import com.example.ecommerce_api.model.*;
import com.example.ecommerce_api.model.dto.request.OrderRequest;
import com.example.ecommerce_api.model.dto.request.OrderStatusUpdateRequest;
import com.example.ecommerce_api.model.dto.response.OrderItemResponse;
import com.example.ecommerce_api.model.dto.response.OrderResponse;
import com.example.ecommerce_api.model.enums.OrderStatus;
import com.example.ecommerce_api.model.enums.PaymentStatus;
import com.example.ecommerce_api.model.enums.UserRole;
import com.example.ecommerce_api.repository.CartRepository;
import com.example.ecommerce_api.repository.OrderRepository;
import com.example.ecommerce_api.repository.PaymentRepository;
import com.example.ecommerce_api.repository.ProductRepository;
import com.example.ecommerce_api.service.inf.IOrderService;
import com.example.ecommerce_api.service.inf.IUserService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements IOrderService {

    private final IUserService userService;
    private final OrderRepository orderRepository;
    private final CartRepository cartRepository;
    private final ProductRepository productRepository;
    private final PaymentRepository paymentRepository;

    @Override
    @Transactional
    public OrderResponse createOrder(OrderRequest request) {
        User currentUser = userService.getCurrentUser();
        Cart cart = cartRepository.findByUserId(currentUser.getId()).orElseThrow(() -> new ResourceNotFoundException("Cart not Found!"));

        if (cart.getItems().isEmpty()) {
            throw new BadRequestException("Cart is Empty!");
        }

        Order order = Order.builder()
                .user(currentUser)
                .shippingAddress(request.getShippingAddress())
                .status(OrderStatus.PENDING)
                .totalAmount(0.0)
                .stockDeducted(true)
                .build();

        double total = 0.0;

        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();

            if (product.getStockQuantity() < cartItem.getQuantity())
                throw new BadRequestException("There is no enough stock for Product : " + product.getTitle());

            OrderItem orderItem = OrderItem.builder()
                    .order(order)
                    .priceAtPurchase(product.getPrice())
                    .quantity(cartItem.getQuantity())
                    .product(product)
                    .build();

            order.getItems().add(orderItem);
            product.setStockQuantity(product.getStockQuantity() - cartItem.getQuantity());
            productRepository.save(product);
            total = total + (product.getPrice() * cartItem.getQuantity());
        }
        order.setTotalAmount(total);
        Order savedOrder = orderRepository.save(order);

        cart.getItems().clear();
        cartRepository.save(cart);

        return mapToOrderResponse(savedOrder);
    }

    @Override
    public List<OrderResponse> getMyOrders() {
        User currentUser = userService.getCurrentUser();
        return orderRepository.findByUserIdOrderByOrderDateDesc(currentUser.getId()).stream()
                .map(this::mapToOrderResponse)
                .toList();

    }

    @Override
    public OrderResponse getOrderById(Long id) {
        User currentUser = userService.getCurrentUser();
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: " + id));
        if (currentUser.getRole() != UserRole.ADMIN && !order.getUser().getId().equals(currentUser.getId())) {
            throw new UnauthorizedException("You are not authorized to access this order!");
        }
        return mapToOrderResponse(order);
    }

    @Override
    @Transactional
    public OrderResponse updateOrderStatus(OrderStatusUpdateRequest request) {
        Order order = orderRepository.findById(request.getId())
                .orElseThrow(()-> new ResourceNotFoundException("Order not found with ID: "+request.getId()));
        User currentUser = userService.getCurrentUser();
        if (currentUser.getRole() != UserRole.ADMIN && !order.getUser().getId().equals(currentUser.getId())) {
            throw new UnauthorizedException("You are not authorized to update this order!");
        }

        if(order.getStatus().equals(OrderStatus.DELIVERED) || order.getStatus().equals(OrderStatus.CANCELLED))
            throw new BadRequestException("Cannot Update Status when it is delivered or cancelled!");
        order.setStatus(request.getStatus());

        if (request.getStatus().equals(OrderStatus.CANCELLED) && !Boolean.FALSE.equals(order.getStockDeducted())){
            for(OrderItem orderItem: order.getItems()){
                Product product = orderItem.getProduct();
                product.setStockQuantity(product.getStockQuantity() + orderItem.getQuantity());
                productRepository.save(product);
            }
            order.setStockDeducted(false);
        }
        Order updatedOrder = orderRepository.save(order);
        return mapToOrderResponse(updatedOrder);
    }

    private OrderResponse mapToOrderResponse(Order order){
        List<OrderItemResponse> orderitems = order.getItems().stream()
                .map(this::mapToOrderItemResponse)
                .toList();

        List<Payment> payments = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId());
        Payment primaryPayment = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.PAID)
                .findFirst()
                .orElse(payments.isEmpty() ? null : payments.get(0));

        return OrderResponse.builder()
                .id(order.getId())
                .orderDate(order.getOrderDate())
                .status(order.getStatus())
                .paymentStatus(primaryPayment != null ? primaryPayment.getStatus() : null)
                .paymentMethod(primaryPayment != null ? primaryPayment.getPaymentMethod() : null)
                .razorpayOrderId(primaryPayment != null ? primaryPayment.getRazorpayOrderId() : null)
                .razorpayPaymentId(primaryPayment != null ? primaryPayment.getRazorpayPaymentId() : null)
                .failureReason(primaryPayment != null ? primaryPayment.getFailureReason() : null)
                .paidAt(primaryPayment != null ? primaryPayment.getPaidAt() : null)
                .shippingAddress(order.getShippingAddress())
                .totalAmount(order.getTotalAmount())
                .userId(order.getUser().getId())
                .items(orderitems)
                .build();
    }

    private OrderItemResponse mapToOrderItemResponse(OrderItem orderItem){
     return OrderItemResponse.builder()
             .id(orderItem.getId())
             .productId(orderItem.getProduct().getId())
             .quantity(orderItem.getQuantity())
             .priceAtPurchase(orderItem.getPriceAtPurchase())
             .productTitle(orderItem.getProduct().getTitle())
             .productBrand(orderItem.getProduct().getBrand())
             .productModel(orderItem.getProduct().getModel())
             .productImageUrl(orderItem.getProduct().getImageUrl())
             .subTotal(orderItem.getQuantity() * orderItem.getPriceAtPurchase())
             .build();
    }
}

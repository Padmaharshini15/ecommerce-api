package com.example.ecommerce_api.repository;

import com.example.ecommerce_api.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByRazorpayOrderId(String razorpayOrderId);
    Optional<Payment> findTopByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<Payment> findByOrderIdOrderByCreatedAtDesc(Long orderId);
}

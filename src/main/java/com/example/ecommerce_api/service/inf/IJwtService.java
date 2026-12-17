package com.example.ecommerce_api.service.inf;

import com.example.ecommerce_api.model.User;
import org.springframework.security.core.userdetails.UserDetails;

import javax.crypto.SecretKey;

public interface IJwtService {

    String generateToken(String email);

    String generateToken(User user);

    SecretKey getKey();

    boolean validateToken(String token, UserDetails userDetails);

    String extractUserEmail(String token);
}
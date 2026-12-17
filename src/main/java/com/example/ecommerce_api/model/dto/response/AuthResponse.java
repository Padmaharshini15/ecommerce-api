package com.example.ecommerce_api.model.dto.response;

import com.example.ecommerce_api.model.enums.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Response returned after successful authentication")
public class AuthResponse {

    @Schema(
            description = "JWT access token generated after successful login",
            example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9..."
    )
    private String token;


    @Schema(
            description = "Role of the authenticated user",
            example = "USER"
    )
    private UserRole role;

    @Schema(
            description = "Database ID of the authenticated user",
            example = "10"
    )
    private Long userId;

    @Schema(
            description = "Email of the authenticated user",
            example = "user@example.com"
    )
    private String email;

    @Schema(
            description = "First name of the authenticated user",
            example = "John"
    )
    private String firstName;

    @Schema(
            description = "Last name of the authenticated user",
            example = "Doe"
    )
    private String lastName;
}

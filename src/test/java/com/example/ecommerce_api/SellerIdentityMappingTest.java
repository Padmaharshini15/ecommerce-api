package com.example.ecommerce_api;

import com.example.ecommerce_api.controller.AuthController;
import com.example.ecommerce_api.controller.ProductController;
import com.example.ecommerce_api.model.Product;
import com.example.ecommerce_api.model.User;
import com.example.ecommerce_api.model.dto.request.LoginRequest;
import com.example.ecommerce_api.model.dto.response.AuthResponse;
import com.example.ecommerce_api.model.dto.response.ProductResponse;
import com.example.ecommerce_api.model.enums.UserRole;
import com.example.ecommerce_api.repository.CartRepository;
import com.example.ecommerce_api.repository.ProductRepository;
import com.example.ecommerce_api.repository.UserRepository;
import com.example.ecommerce_api.repository.WishlistRepository;
import com.example.ecommerce_api.service.impl.AuthServiceImpl;
import com.example.ecommerce_api.service.impl.JwtServiceImpl;
import com.example.ecommerce_api.service.impl.ProductServiceImpl;
import com.example.ecommerce_api.service.inf.IAuthService;
import com.example.ecommerce_api.service.inf.IProductService;
import com.example.ecommerce_api.service.inf.IUserService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SellerIdentityMappingTest {

    @Test
    void jwtTokenIncludesAuthenticatedUserIdRoleAndNames() {
        JwtServiceImpl jwtService = new JwtServiceImpl();
        User seller = User.builder()
                .id(42L)
                .firstName("Jane")
                .lastName("Seller")
                .email("jane.seller@example.com")
                .role(UserRole.SELLER)
                .password("encoded")
                .build();

        String token = jwtService.generateToken(seller);
        Claims claims = Jwts.parser()
                .verifyWith(jwtService.getKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();

        assertEquals("jane.seller@example.com", claims.getSubject());
        assertEquals(42L, ((Number) claims.get("userId")).longValue());
        assertEquals(42L, ((Number) claims.get("id")).longValue());
        assertEquals("SELLER", claims.get("role"));
        assertEquals("Jane", claims.get("firstName"));
        assertEquals("Seller", claims.get("lastName"));
    }

    @Test
    void loginReturnsAuthenticatedDatabaseUserIdAndJwtWithUserId() {
        UserRepository userRepository = mock(UserRepository.class);
        CartRepository cartRepository = mock(CartRepository.class);
        WishlistRepository wishlistRepository = mock(WishlistRepository.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);
        AuthenticationManager authManager = mock(AuthenticationManager.class);
        JwtServiceImpl jwtService = new JwtServiceImpl();

        User seller = User.builder()
                .id(77L)
                .firstName("Alex")
                .lastName("Merchant")
                .email("alex@example.com")
                .role(UserRole.SELLER)
                .password(encoder.encode("secret123"))
                .build();

        when(userRepository.findByEmail("alex@example.com")).thenReturn(Optional.of(seller));
        Authentication auth = new UsernamePasswordAuthenticationToken("alex@example.com", "secret123", List.of());
        when(authManager.authenticate(any())).thenReturn(auth);

        AuthServiceImpl authService = new AuthServiceImpl(
                userRepository,
                cartRepository,
                wishlistRepository,
                encoder,
                authManager,
                jwtService
        );

        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("secret123");

        AuthResponse response = authService.login(req);

        assertEquals(77L, response.getUserId());
        assertEquals(UserRole.SELLER, response.getRole());
        assertEquals("alex@example.com", response.getEmail());
        assertEquals("Alex", response.getFirstName());
        assertEquals("Merchant", response.getLastName());
        assertNotNull(response.getToken());

        Claims claims = Jwts.parser()
                .verifyWith(jwtService.getKey())
                .build()
                .parseSignedClaims(response.getToken())
                .getPayload();
        assertEquals(77L, ((Number) claims.get("userId")).longValue());
    }

    @Test
    void productResponseExposesSellerIdIncludingOutOfStockProducts() {
        ProductRepository productRepository = mock(ProductRepository.class);
        IUserService userService = mock(IUserService.class);

        User sellerOne = User.builder().id(77L).firstName("Alex").lastName("Merchant").email("alex@example.com").role(UserRole.SELLER).build();
        User sellerTwo = User.builder().id(88L).firstName("Other").lastName("Seller").email("other@example.com").role(UserRole.SELLER).build();

        Product inStock = Product.builder()
                .id(1L).title("Laptop").brand("BrandA").model("M1").description("A laptop with detailed specs over twenty chars")
                .price(50000.0).stockQuantity(5).category("Laptops").imageUrl("https://example.com/1.jpg").seller(sellerOne)
                .build();
        Product outOfStock = Product.builder()
                .id(2L).title("Watch").brand("BrandB").model("W1").description("A watch with detailed specs over twenty chars")
                .price(15000.0).stockQuantity(0).category("Accessories").imageUrl("https://example.com/2.jpg").seller(sellerOne)
                .build();
        Product otherSellerProduct = Product.builder()
                .id(3L).title("Phone").brand("BrandC").model("P1").description("A phone with detailed specs over twenty chars")
                .price(30000.0).stockQuantity(3).category("Mobile").imageUrl("https://example.com/3.jpg").seller(sellerTwo)
                .build();

        when(productRepository.findAll()).thenReturn(List.of(inStock, outOfStock, otherSellerProduct));

        ProductServiceImpl productService = new ProductServiceImpl(productRepository, userService);
        List<ProductResponse> responses = productService.getAllProducts();

        assertEquals(3, responses.size());
        assertEquals(77L, responses.get(0).getSellerId());
        assertEquals(77L, responses.get(1).getSellerId());
        assertEquals(0, responses.get(1).getStockQuantity());
        assertEquals(88L, responses.get(2).getSellerId());
    }

    @Test
    void controllerJsonSerializesUserIdAndSellerIdFields() throws Exception {
        IAuthService authService = mock(IAuthService.class);
        when(authService.login(any())).thenReturn(AuthResponse.builder()
                .token("jwt-token")
                .role(UserRole.SELLER)
                .userId(77L)
                .email("alex@example.com")
                .firstName("Alex")
                .lastName("Merchant")
                .build());

        MockMvc authMvc = MockMvcBuilders.standaloneSetup(new AuthController(authService)).build();
        authMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("{\"email\":\"alex@example.com\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.role").value("SELLER"))
                .andExpect(jsonPath("$.userId").value(77));

        IProductService productService = mock(IProductService.class);
        when(productService.getAllProducts()).thenReturn(List.of(
                ProductResponse.builder()
                        .id(1L)
                        .title("Laptop")
                        .sellerId(77L)
                        .sellerName("Alex Merchant")
                        .stockQuantity(0)
                        .build()
        ));

        MockMvc productMvc = MockMvcBuilders.standaloneSetup(new ProductController(productService)).build();
        productMvc.perform(get("/api/v1/product/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sellerId").value(77))
                .andExpect(jsonPath("$[0].stockQuantity").value(0));
    }
}

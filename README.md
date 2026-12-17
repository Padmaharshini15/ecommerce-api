# Shopora – Multi-Vendor E-Commerce Backend API

A secure and scalable RESTful backend application for a multi-vendor e-commerce platform, built using Java and Spring Boot.

## Overview

Shopora provides backend services for an e-commerce platform where multiple sellers can manage their products while customers can browse products, manage shopping carts, place orders, and complete payments.

The application supports role-based access for Admin, Seller, and Customer users.

## Tech Stack

- **Language:** Java 17
- **Backend Framework:** Spring Boot
- **Security:** Spring Security, JWT, BCrypt
- **Database:** PostgreSQL
- **ORM:** Spring Data JPA, Hibernate
- **API Architecture:** RESTful APIs
- **Payment Gateway:** Razorpay
- **Build Tool:** Maven
- **API Documentation:** Swagger / OpenAPI

## Key Features

### Authentication & Authorization
- User authentication using JWT.
- Password encryption using BCrypt.
- Role-based access control for Admin, Seller, and Customer.

### Product Management
- Seller-specific product management.
- Create, update, view, and manage products.
- Product access restricted according to seller identity.

### Shopping & Orders
- Shopping cart management.
- Wishlist functionality.
- Order creation and management.
- Customer-specific order handling.

### Payment Integration
- Razorpay payment gateway integration.
- Server-side payment signature verification.
- Order confirmation after successful payment verification.
- Automatic cart clearing after verified successful payment.

## Architecture

The backend follows a layered architecture:

- **Controller Layer:** Handles HTTP requests and API responses.
- **Service Layer:** Contains business logic.
- **Repository Layer:** Handles database operations using Spring Data JPA.
- **Entity Layer:** Defines database entities.
- **Configuration Layer:** Manages application configuration and security.

## Getting Started

### Prerequisites

- Java 17
- Maven
- PostgreSQL
- Razorpay Test Mode credentials

### Setup

1. Clone the repository:

   ```bash
   git clone https://github.com/Padmaharshini15/ecommerce-api.git
   ```

2. Navigate to the project directory:

   ```bash
   cd ecommerce-api
   ```

3. Create a PostgreSQL database named `ecommerce`.

4. Configure the database connection in `application.properties`.

5. Set Razorpay credentials as backend environment variables:

   ```powershell
   $env:RAZORPAY_KEY_ID="your_test_key_id"
   $env:RAZORPAY_KEY_SECRET="your_test_key_secret"
   ```

6. Run the application:

   ```bash
   mvn spring-boot:run
   ```

The backend application runs at:

`http://localhost:8080`

## API Documentation

Swagger UI is available when the application is running, if enabled:

`http://localhost:8080/swagger-ui/index.html`

## Security Notes

- Never commit API secrets or database credentials.
- Payment verification is performed on the backend.
- Protected operations require authenticated users with appropriate roles.

## Developer

**Padmaharshini A.**

- GitHub: [Padmaharshini15](https://github.com/Padmaharshini15)
- LinkedIn: [Padmaharshini](https://linkedin.com/in/padmaharshini)

---

*Shopora – Building a secure multi-vendor shopping experience.*
package com.example.inventarymanagement.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import com.example.inventarymanagement.dto.ApiErrorResponse;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        request = new MockHttpServletRequest("GET", "/api/v1/test");
    }

    @Test
    void handleNotFound_returns404WithMessage() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleNotFound(new ResourceNotFoundException("Product not found"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(404);
        assertThat(response.getBody().getMessage()).isEqualTo("Product not found");
    }

    @Test
    void handleBusiness_businessValidationException_returns400() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleBusiness(new BusinessValidationException("Invalid input"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getMessage()).isEqualTo("Invalid input");
    }

    @Test
    void handleBusiness_invalidStateTransition_returns400() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleBusiness(new InvalidStateTransitionException("Cannot transition"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void handleBusinessRule_returns400() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleBusinessRule(new BusinessRuleException("Rule violated"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getMessage()).isEqualTo("Rule violated");
    }

    @Test
    void handleDuplicate_returns409() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleDuplicate(new DuplicateResourceException("Already exists"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getStatus()).isEqualTo(409);
    }

    @Test
    void handleValidation_returns400WithFieldDetails() throws Exception {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "target");
        bindingResult.addError(new FieldError("target", "name", "must not be blank"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

        ResponseEntity<ApiErrorResponse> response = handler.handleValidation(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getMessage()).isEqualTo("Validation failed");
        assertThat(response.getBody().getDetails()).contains("name: must not be blank");
    }

    @Test
    void handleAuthentication_returns401() {
        AuthenticationException ex = new AuthenticationException("Bad credentials") {
        };
        ResponseEntity<ApiErrorResponse> response = handler.handleAuthentication(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().getMessage()).isEqualTo("Invalid username or password");
    }

    @Test
    void handleUnauthorized_returns401WithMessage() {
        ResponseEntity<ApiErrorResponse> response = handler
                .handleUnauthorized(new UnauthorizedException("Token expired"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().getMessage()).isEqualTo("Token expired");
    }

    @Test
    void handleAccessDenied_returns403() {
        ResponseEntity<ApiErrorResponse> response = handler.handleAccessDenied(new AccessDeniedException("Forbidden"),
                request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody().getMessage()).isEqualTo("Access denied");
    }

    @Test
    void handleUnknown_returns500WithoutExposingDetails() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnknown(new RuntimeException("internal secret"),
                request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getMessage()).isEqualTo("Unexpected server error");
        // Internal exception message must NOT be exposed
        assertThat(response.getBody().getDetails()).doesNotContain("internal secret");
    }

    @Test
    void errorResponse_containsTimestampAndPath() {
        ResponseEntity<ApiErrorResponse> response = handler.handleNotFound(new ResourceNotFoundException("Not found"),
                request);

        assertThat(response.getBody().getTimestamp()).isNotNull();
        assertThat(response.getBody().getPath()).isEqualTo("/api/v1/test");
    }
}

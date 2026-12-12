package com.utn.corralon.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleBadRequest_shouldMapDuplicatedVariantErrorTo400() {
        ResponseEntity<String> response = handler.handleBadRequest(
                new BadRequestException("Duplicate product variant ID in cart: test"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("Duplicate product variant ID");
    }

    @Test
    void handleBusinessRule_shouldMapIdempotencyConflictTo409() {
        ResponseEntity<String> response = handler.handleBusinessRule(
                new BusinessRuleException(
                        "Idempotency-Key already used with different checkout parameters"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("Idempotency-Key");
    }

    @Test
    void handleLockingFailure_shouldMapDeadlocksTo409WithARetryMessage() {
        ResponseEntity<String> response = handler.handleLockingFailure(
                new org.springframework.dao.CannotAcquireLockException("Deadlock found when trying to get lock"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("Volvé a intentarlo");
        // No se filtra el detalle tecnico de la base.
        assertThat(response.getBody()).doesNotContain("Deadlock");
    }

    @Test
    void handleResourceNotFound_shouldMapMissingCartItemTo404() {
        UUID variantId = UUID.randomUUID();

        ResponseEntity<String> response = handler.handleResourceNotFound(
                new ResourceNotFoundException(
                        "Cart item for product variant not found with ID: ",
                        variantId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains(variantId.toString());
    }

    @Test
    void handleCheckoutPriceChanged_shouldMapTo409WithTheCodeAndBothTotals() {
        ResponseEntity<java.util.Map<String, Object>> response = handler.handleCheckoutPriceChanged(
                new CheckoutPriceChangedException(new java.math.BigDecimal("30000.00"), new java.math.BigDecimal("20000.00")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("code", "CHECKOUT_PRICE_CHANGED");
        assertThat(response.getBody().get("expectedTotal")).isEqualTo(new java.math.BigDecimal("30000.00"));
        assertThat(response.getBody().get("currentTotal")).isEqualTo(new java.math.BigDecimal("20000.00"));
        assertThat((String) response.getBody().get("message")).contains("precios cambiaron");
    }

    // 403 y no 401: la persona tiene sesion, pero no puede operar sobre un recurso ajeno. Un 401 haria que Angular
    // cierre la sesion (auth-interceptor), que no corresponde aca.
    @Test
    void handleUnauthorized_shouldMapAForeignResourceTo403NotTo401() {
        ResponseEntity<String> response = handler.handleUnauthorized(
                new UnauthorizedException("You can only access your own orders"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("your own orders");
    }
}

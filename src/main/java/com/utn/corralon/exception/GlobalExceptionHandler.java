package com.utn.corralon.exception;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import java.util.HashMap;
import java.util.Map;

/**
 * Traduce las excepciones a respuestas HTTP. El cuerpo de error tiene tres formas, y Angular las lee en
 * {@code shared/validation/api-error.ts} (apiErrorMessage):
 * <ul>
 *   <li>texto plano: reglas de negocio, 404, 409, 429 y similares; se muestra tal cual;</li>
 *   <li>{@code {code, message, ...}}: errores que el cliente distingue por {@code code} (correo sin verificar,
 *       precio cambiado, Mercado Pago, geocodificacion, transferencia del carrito);</li>
 *   <li>{@code {campo: mensaje}}: validacion de campos (400); Angular arma "Revisa los siguientes datos".</li>
 * </ul>
 * Al agregar una excepcion, conviene elegir una de estas formas en lugar de inventar otra.
 * <p>
 * Los 401 no pasan por aca: los emiten {@code RestAuthenticationEntryPoint} y {@code JwtAuthenticationFilter} con
 * {@code {error, status, path}}. Angular los distingue por el codigo (cierra la sesion) y no muestra ese cuerpo.
 * El 403 de {@link UnauthorizedException} es "autenticado, pero sin acceso a ese recurso".
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<String> handleResourceNotFound(ResourceNotFoundException ex) {
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(ex.getMessage());
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ResponseEntity<String> handleEmailAlreadyExists(EmailAlreadyExistsException ex) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(ex.getMessage());
    }
    @ExceptionHandler(StockInsufficientException.class)
    public ResponseEntity<String> handleStockInsufficient(StockInsufficientException ex) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(ex.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<String> handleBusinessRule(BusinessRuleException ex) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(ex.getMessage());
    }
    // Transferencia del carrito de invitado rechazada por completo: el cuerpo lista cada linea y su motivo.
    @ExceptionHandler(CartTransferUnavailableException.class)
    public ResponseEntity<Map<String, Object>> handleCartTransferUnavailable(CartTransferUnavailableException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", CartTransferUnavailableException.CODE);
        body.put("message", ex.getMessage());
        body.put("problems", ex.getProblems());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(body);
    }

    // El total del carrito cambio desde que el cliente lo vio (por ejemplo, vencio una promocion): no se creo pedido.
    @ExceptionHandler(CheckoutPriceChangedException.class)
    public ResponseEntity<Map<String, Object>> handleCheckoutPriceChanged(CheckoutPriceChangedException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", CheckoutPriceChangedException.CODE);
        body.put("message", ex.getMessage());
        body.put("expectedTotal", ex.getExpectedTotal());
        body.put("currentTotal", ex.getCurrentTotal());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(body);
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<String> handleBadRequest(BadRequestException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error -> {
            errors.put(error.getField(), error.getDefaultMessage());
        });
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errors);
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<String> handleUnauthorized(UnauthorizedException ex) {
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(ex.getMessage());
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<String> handleTooManyLoginAttempts(TooManyLoginAttemptsException ex) {
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(ex.getMessage());
    }

    // Cuenta pendiente de verificar su correo: sin sesion. El codigo permite al cliente ofrecer el reenvio.
    @ExceptionHandler(EmailNotVerifiedException.class)
    public ResponseEntity<Map<String, String>> handleEmailNotVerified(EmailNotVerifiedException ex) {
        Map<String, String> body = new HashMap<>();
        body.put("code", EmailNotVerifiedException.CODE);
        body.put("message", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(body);
    }

    // El enlace es de una cuenta que ya confirmo su correo: el cliente muestra un aviso, sin error ni sesion.
    @ExceptionHandler(EmailAlreadyVerifiedException.class)
    public ResponseEntity<Map<String, String>> handleEmailAlreadyVerified(EmailAlreadyVerifiedException ex) {
        Map<String, String> body = new HashMap<>();
        body.put("code", EmailAlreadyVerifiedException.CODE);
        body.put("message", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(body);
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<String> handleTooManyRequests(TooManyRequestsException ex) {
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(ex.getMessage());
    }

    // El proveedor de mapas no respondio. El codigo permite al frontend ofrecer la carga manual; sin datos del pedido.
    @ExceptionHandler(GeocodingUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleGeocodingUnavailable(GeocodingUnavailableException ex) {
        HttpStatus status = switch (ex.getReason()) {
            case NOT_CONFIGURED, REJECTED_KEY -> HttpStatus.SERVICE_UNAVAILABLE;
            case QUOTA_EXCEEDED -> HttpStatus.TOO_MANY_REQUESTS;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case CONNECTION, BAD_RESPONSE -> HttpStatus.BAD_GATEWAY;
        };
        return ResponseEntity
                .status(status)
                .body(Map.of("code", "GEOCODING_" + ex.getReason().name(), "message", ex.getMessage()));
    }

    @ExceptionHandler(MercadoPagoUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleMercadoPagoUnavailable(MercadoPagoUnavailableException ex) {
        HttpStatus status = ex.getReason() == MercadoPagoUnavailableException.Reason.NOT_AVAILABLE
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
        return ResponseEntity
                .status(status)
                .body(Map.of("code", "MERCADOPAGO_" + ex.getReason().name(), "message", ex.getMessage()));
    }

    // Dos operaciones compitieron por las mismas filas y la base corto una
    // (interbloqueo o espera agotada). No se aplico ningun cambio: se puede
    // reintentar.
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<String> handleLockingFailure(PessimisticLockingFailureException ex) {
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body("La operación coincidió con otra en curso y no se aplicó. Volvé a intentarlo.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<String> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity
                .status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body("Each image must be smaller than 5 MB.");
    }

    // El servicio de imagenes (Cloudinary) fallo: el pedido era valido, el problema esta del lado del proveedor.
    @ExceptionHandler(ImageStorageUnavailableException.class)
    public ResponseEntity<String> handleImageStorageUnavailable(ImageStorageUnavailableException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_GATEWAY)
                .body(ex.getMessage());
    }

    @ExceptionHandler(FileStorageException.class)
    public ResponseEntity<String> handleFileStorage(FileStorageException ex) {
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ex.getMessage());
    }

    // -------------------------------------------------------------------------
    // Errores del pedido que antes terminaban en 500
    // -------------------------------------------------------------------------

    // JSON mal formado o con un tipo que no corresponde (texto donde va un
    // numero, un decimal donde va un entero, un valor de enumeracion inexistente).
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<String> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body("El cuerpo de la solicitud no es válido: revisá el formato y el tipo de cada dato.");
    }

    // Parametro de ruta o de consulta con un formato invalido (por ejemplo,
    // un identificador que no es un UUID).
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<String> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body("El valor del parámetro '" + ex.getName() + "' no es válido.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<String> handleMissingParameter(MissingServletRequestParameterException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body("Falta el parámetro obligatorio '" + ex.getParameterName() + "'.");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<String> handleMissingHeader(MissingRequestHeaderException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body("Falta el encabezado obligatorio '" + ex.getHeaderName() + "'.");
    }

    // Validaciones declaradas en las entidades o en parametros.
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, String>> handleConstraintViolation(ConstraintViolationException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getConstraintViolations().forEach(violation ->
                errors.put(violation.getPropertyPath().toString(), violation.getMessage()));
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errors);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ex.getMessage());
    }

    // La base rechazo el cambio por una restriccion (un valor duplicado, una
    // referencia inexistente). El detalle queda en el log, no en la respuesta.
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<String> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body("La operación entra en conflicto con datos existentes.");
    }

    // -------------------------------------------------------------------------
    // Seguridad: estas excepciones no se resuelven aca. Se relanzan para que
    // las maneje Spring Security (401 o 403). Sin esto, el manejador general
    // de abajo las convertiria en 500.
    // -------------------------------------------------------------------------

    @ExceptionHandler(AccessDeniedException.class)
    public void rethrowAccessDenied(AccessDeniedException ex) {
        throw ex;
    }

    @ExceptionHandler(AuthenticationException.class)
    public void rethrowAuthentication(AuthenticationException ex) {
        throw ex;
    }

    // -------------------------------------------------------------------------
    // Cualquier otro error
    // -------------------------------------------------------------------------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<String> handleUnexpected(Exception ex) {
        // Las excepciones propias de Spring MVC (ruta inexistente, metodo no
        // permitido, tipo de contenido no soportado) ya traen su codigo.
        if (ex instanceof ErrorResponse errorResponse) {
            return ResponseEntity
                    .status(errorResponse.getStatusCode())
                    .body("No se pudo procesar la solicitud.");
        }

        // Error no previsto: el detalle va al log, nunca a la respuesta.
        log.error("Unexpected error", ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body("Ocurrió un error inesperado. Intentá nuevamente más tarde.");
    }
}

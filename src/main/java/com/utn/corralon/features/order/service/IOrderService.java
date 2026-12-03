package com.utn.corralon.features.order.service;

import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.order.dto.OrderAdminResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.dto.OrderSummaryDTO;
import com.utn.corralon.features.order.enums.DeliveryType;

import java.util.List;
import java.util.UUID;

public interface IOrderService {

    OrderResponseDTO createFromCart(
            CartEntity cart, UUID addressId,
             DeliveryType deliveryType  // null = retiro en sucursal
    );

    OrderResponseDTO createFromCart(
            CartEntity cart,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            String checkoutRequestHash
    );

    /**
     * Crea el pedido con las cotizaciones YA calculadas (una por linea del carrito, en el mismo orden): el checkout
     * las compara con expectedTotal y esas mismas se guardan, sin volver a calcular precios.
     */
    OrderResponseDTO createFromCart(
            CartEntity cart,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            String checkoutRequestHash,
            List<com.utn.corralon.features.pricing.engine.PriceQuote> quotes
    );

    List<OrderAdminResponseDTO> getAll();

    OrderResponseDTO getByExternalId(UUID externalId, String username);

    List<OrderSummaryDTO> getOrdersByUser(String username);

    /**
     * Pedidos del cliente que estan pendientes de pago y todavia se pueden
     * pagar, con su detalle completo, del mas reciente al mas antiguo.
     */
    List<OrderResponseDTO> getPendingOrdersByUser(String username);

    OrderAdminResponseDTO getAdminOrder(UUID externalId);

    void cancelOrder(UUID externalId, String username);

    List<OrderSummaryDTO> getOrdersByUserId(UUID userExternalId);
}

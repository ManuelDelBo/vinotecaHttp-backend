package com.utn.vinoteca.features.order.mapper;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.address.entity.AddressEntity;
import com.utn.vinoteca.features.order.dto.OrderAdminResponseDTO;
import com.utn.vinoteca.features.order.dto.OrderSummaryDTO;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.order.util.OrderExpirationPolicy;
import com.utn.vinoteca.features.orderItem.dto.OrderItemResponseDTO;
import com.utn.vinoteca.features.orderItem.mapper.OrderItemMapper;
import com.utn.vinoteca.features.user.entity.UserEntity;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OrderMapper {

    private final ModelMapper modelMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderRepository orderRepository;


    public OrderEntity toEntity(UserEntity user, AddressEntity address, DeliveryType deliveryType)
    {

        LocalDateTime createdAt = AppTime.now();

        OrderEntity order =
                OrderEntity.builder()
                        .user(user)
                        .address(address)
                        .deliveryType(deliveryType)
                        .createdAt(createdAt)
                        .expiresAt(OrderExpirationPolicy.calculateExpiresAt(createdAt))
                        .status(OrderStatus.PENDING_PAYMENT)
                        .build();

        return order;
    }


    // Los campos se copian uno por uno, sin ModelMapper: un mapeo automatico
    // puede recorrer la relacion con la direccion, y si el cliente la borro
    // despues de comprar esa lectura falla (las direcciones borradas quedan
    // fuera de toda consulta). La direccion de entrega se toma de la copia
    // guardada en el propio pedido.
    public OrderResponseDTO toResponseDTO(OrderEntity orderEntity) {

        OrderResponseDTO dto = new OrderResponseDTO();

        dto.setExternalId(orderEntity.getExternalId());
        dto.setUserExternalId(orderEntity.getUser().getExternalId());
        dto.setAddressExternalId(resolveAddressExternalId(orderEntity));
        dto.setTotal(orderEntity.getTotal());
        dto.setItemsOriginalTotal(orderEntity.getItemsOriginalTotal());
        dto.setPromotionsDiscountTotal(orderEntity.getPromotionsDiscountTotal());
        dto.setCreatedAt(orderEntity.getCreatedAt());
        dto.setExpiresAt(orderEntity.getExpiresAt());
        dto.setStatus(orderEntity.getStatus());
        dto.setCancellationReason(orderEntity.getCancellationReason());
        dto.setCancelledAt(orderEntity.getCancelledAt());
        dto.setDeliveryType(orderEntity.getDeliveryType());
        dto.setDeliveryStreet(orderEntity.getDeliveryStreet());
        dto.setDeliveryStreetNumber(orderEntity.getDeliveryStreetNumber());
        dto.setDeliveryFloor(orderEntity.getDeliveryFloor());
        dto.setDeliveryApartmentNumber(orderEntity.getDeliveryApartmentNumber());
        dto.setDeliveryCity(orderEntity.getDeliveryCity());
        dto.setDeliveryZipCode(orderEntity.getDeliveryZipCode());
        dto.setDeliveryProvince(orderEntity.getDeliveryProvince());
        dto.setDeliveryCountryCode(orderEntity.getDeliveryCountryCode());
        dto.setDeliveryLatitude(orderEntity.getDeliveryLatitude());
        dto.setDeliveryLongitude(orderEntity.getDeliveryLongitude());
        dto.setItems(mapItems(orderEntity));

        return dto;
    }

    public OrderAdminResponseDTO toAdminResponse(OrderEntity order) {

        OrderAdminResponseDTO dto = new OrderAdminResponseDTO();

        dto.setExternalId(order.getExternalId());
        dto.setUserExternalId(order.getUser().getExternalId());
        dto.setCustomerName(order.getUser().getName() + " " + order.getUser().getLastName());
        dto.setAddressExternalId(resolveAddressExternalId(order));
        dto.setTotal(order.getTotal());
        dto.setItemsOriginalTotal(order.getItemsOriginalTotal());
        dto.setPromotionsDiscountTotal(order.getPromotionsDiscountTotal());
        dto.setStatus(order.getStatus());
        dto.setCreatedAt(order.getCreatedAt());
        dto.setExpiresAt(order.getExpiresAt());
        dto.setCancellationReason(order.getCancellationReason());
        dto.setCancelledAt(order.getCancelledAt());
        dto.setDeliveryType(order.getDeliveryType());
        dto.setDeliveryStreet(order.getDeliveryStreet());
        dto.setDeliveryStreetNumber(order.getDeliveryStreetNumber());
        dto.setDeliveryFloor(order.getDeliveryFloor());
        dto.setDeliveryApartmentNumber(order.getDeliveryApartmentNumber());
        dto.setDeliveryCity(order.getDeliveryCity());
        dto.setDeliveryZipCode(order.getDeliveryZipCode());
        dto.setDeliveryProvince(order.getDeliveryProvince());
        dto.setDeliveryCountryCode(order.getDeliveryCountryCode());
        dto.setDeliveryLatitude(order.getDeliveryLatitude());
        dto.setDeliveryLongitude(order.getDeliveryLongitude());
        dto.setItems(mapItems(order));

        return dto;
    }


    public OrderSummaryDTO toSummary(OrderEntity order) {
        OrderSummaryDTO dto = new OrderSummaryDTO();

        dto.setExternalId(order.getExternalId());
        dto.setTotal(order.getTotal());
        dto.setStatus(order.getStatus());
        dto.setCreatedAt(order.getCreatedAt());
        dto.setExpiresAt(order.getExpiresAt());

        return dto;
    }

    private List<OrderItemResponseDTO> mapItems(OrderEntity order) {
        return order.getItems() == null
                ? List.of()
                : order.getItems().stream().map(orderItemMapper::toResponseDTO).toList();
    }

    /**
     * Identificador de la direccion elegida en el checkout, o null si el
     * pedido es con retiro o si el cliente borro esa direccion despues.
     *
     * Se consulta por separado en lugar de leer order.getAddress(): acceder a
     * una direccion borrada lanza una excepcion, y eso no puede impedir ver,
     * pagar, cancelar ni vencer el pedido.
     */
    private UUID resolveAddressExternalId(OrderEntity order) {
        // getAddress() devuelve una referencia sin cargarla; solo indica si
        // el pedido tiene direccion asociada.
        if (order.getAddress() == null || order.getId() == null) {
            return null;
        }

        return orderRepository.findActiveAddressExternalIdByOrderId(order.getId()).orElse(null);
    }

}

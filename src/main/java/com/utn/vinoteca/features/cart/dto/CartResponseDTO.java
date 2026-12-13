package com.utn.vinoteca.features.cart.dto;

import com.utn.vinoteca.features.cart_item.dto.CartItemResponseDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartResponseDTO {
   private UUID externalId;
   private UUID userExternalId;
   private LocalDateTime lastUpdated;
   // Suma solo los items disponibles.
   private BigDecimal totalAmount;
   // Suma de precio de lista x cantidad y de descuentos de los items disponibles: total + descuentos = lista.
   private BigDecimal itemsOriginalTotal;
   private BigDecimal promotionsDiscountTotal;
   private List<CartItemResponseDTO> cartItems;

   // true si el carrito tiene items y todos estan disponibles: es la
   // condicion para poder iniciar el checkout.
   private Boolean purchasable;

}

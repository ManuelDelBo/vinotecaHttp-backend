package com.utn.vinoteca.features.order.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.user.entity.UserEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrderRepository extends JpaRepository<OrderEntity, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<OrderEntity> {
    Optional<OrderEntity> findByExternalId(UUID externalId);
    List<OrderEntity> findByUser_ExternalId(UUID externalId);
    Page<OrderEntity> findByUser_ExternalId(UUID externalId, Pageable pageable);

    boolean existsByUser(UserEntity user);

    boolean existsByUserAndStatus(UserEntity user, OrderStatus status);
    // Carga anticipada de las relaciones necesarias para mapear la respuesta
    // del replay idempotente sin depender del contexto web (OSIV).
    @EntityGraph(attributePaths = {"items", "items.order", "items.productVariant", "user", "address"})
    Optional<OrderEntity> findByUserAndIdempotencyKey(UserEntity user, String idempotencyKey);

    // Bloqueo pesimista: pago, cancelacion manual y vencimiento compiten por
    // la misma fila y revalidan el estado despues de obtener el lock.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.externalId = :externalId")
    Optional<OrderEntity> findByExternalIdForUpdate(@Param("externalId") UUID externalId);

    // Proyeccion de solo lectura para autorizar la cancelacion manual sin
    // cargar el pedido en el contexto de persistencia antes del lock.
    @Query("SELECT o.user.email FROM OrderEntity o WHERE o.externalId = :externalId")
    Optional<String> findOwnerEmailByExternalId(@Param("externalId") UUID externalId);

    // Direccion del pedido solo si sigue existiendo: las direcciones borradas
    // quedan fuera de toda consulta, asi que devuelve vacio en ese caso.
    @Query("SELECT a.externalId FROM OrderEntity o JOIN o.address a WHERE o.id = :orderId")
    Optional<UUID> findActiveAddressExternalIdByOrderId(@Param("orderId") Long orderId);

    // Pedidos del cliente que todavia se pueden pagar: pendientes y con el
    // plazo vigente. Un pedido vencido que el proceso de vencimiento aun no
    // cancelo no cuenta; uno con la transferencia en revision, si.
    @Query("SELECT o FROM OrderEntity o "
            + "WHERE o.user = :user "
            + "AND o.status = :status "
            + "AND (o.expiresAt IS NULL OR o.expiresAt > :referenceTime OR EXISTS (SELECT p.id FROM PaymentEntity p "
            + "WHERE p.order = o AND p.paymentMethod = 'TRANSFER' AND p.paymentStatus = 'PENDING' "
            + "AND p.transferDeclaredAt IS NOT NULL)) "
            + "ORDER BY o.createdAt DESC")
    List<OrderEntity> findPayableByUser(@Param("user") UserEntity user,
                                        @Param("status") OrderStatus status,
                                        @Param("referenceTime") LocalDateTime referenceTime);

    // Una transferencia en revision sigue ocupando uno de los cupos aunque haya pasado su plazo.
    @Query("SELECT COUNT(o) FROM OrderEntity o "
            + "WHERE o.user = :user "
            + "AND o.status = :status "
            + "AND (o.expiresAt IS NULL OR o.expiresAt > :referenceTime OR EXISTS (SELECT p.id FROM PaymentEntity p WHERE p.order = o AND p.paymentMethod = 'TRANSFER' "
            + "AND p.paymentStatus = 'PENDING' AND p.transferDeclaredAt IS NOT NULL))")
    long countPayableByUser(@Param("user") UserEntity user,
                            @Param("status") OrderStatus status,
                            @Param("referenceTime") LocalDateTime referenceTime);

    @Query("SELECT o.externalId FROM OrderEntity o "
            + "WHERE o.status = :status "
            + "AND o.expiresAt IS NOT NULL "
            + "AND o.expiresAt <= :referenceTime "
            + "AND NOT EXISTS (SELECT p.id FROM PaymentEntity p WHERE p.order = o AND p.paymentMethod = 'TRANSFER' "
            + "AND p.paymentStatus = 'PENDING' AND p.transferDeclaredAt IS NOT NULL)")
    List<UUID> findExpiredOrderExternalIds(@Param("status") OrderStatus status,
                                           @Param("referenceTime") LocalDateTime referenceTime);

    /** Purga de un usuario: quita las coordenadas copiadas en sus pedidos (el resto de la entrega se conserva). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE orders SET delivery_latitude = NULL, delivery_longitude = NULL WHERE user_id = :userId",
            nativeQuery = true)
    int clearDeliveryLocationOfUser(@Param("userId") Long userId);
}

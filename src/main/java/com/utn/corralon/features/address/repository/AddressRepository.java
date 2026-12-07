package com.utn.corralon.features.address.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import com.utn.corralon.features.address.entity.AddressEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AddressRepository extends JpaRepository<AddressEntity, Long> {
    Optional<AddressEntity> findByExternalId(UUID externalId);
    //Accede al externalId de la entidad User relacionada
    List<AddressEntity> findAllByUser_ExternalId(UUID userExternalId);

    // Las consultas de abajo son nativas a proposito: AddressEntity filtra active = true, y las
    // direcciones dadas de baja tambien guardan datos personales.

    /** Cantidad de direcciones del usuario, tambien las dadas de baja. */
    @Query(value = "SELECT COUNT(*) FROM addresses WHERE user_id = :userId", nativeQuery = true)
    long countAllOfUser(@Param("userId") Long userId);

    /** Borra TODAS las direcciones del usuario (solo cuando no tiene pedidos). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM addresses WHERE user_id = :userId", nativeQuery = true)
    int deleteAllOfUser(@Param("userId") Long userId);

    /** Borra las direcciones del usuario que ningun pedido referencia. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM addresses WHERE user_id = :userId "
            + "AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.address_id = addresses.id)", nativeQuery = true)
    int deleteNotUsedByOrders(@Param("userId") Long userId);

    /** Vacia los datos de contacto de las direcciones que quedan (las de pedidos) y las da de baja. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE addresses SET street = 'Eliminada', street_number = '-', floor = NULL, "
            + "apartment_number = NULL, city = '-', zip_code = '-', province = NULL, country_code = NULL, "
            + "latitude = NULL, longitude = NULL, location_confirmed_at = NULL, active = 0 WHERE user_id = :userId",
            nativeQuery = true)
    int scrubAllOfUser(@Param("userId") Long userId);
}
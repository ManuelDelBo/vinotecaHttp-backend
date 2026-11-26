package com.utn.corralon.features.cart.repository;

import com.utn.corralon.features.cart.entity.CartTransferEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CartTransferRepository extends JpaRepository<CartTransferEntity, Long> {

    @Query("SELECT t FROM CartTransferEntity t WHERE t.user.id = :userId AND t.transferId = :transferId")
    Optional<CartTransferEntity> findByUserIdAndTransferId(@Param("userId") Long userId,
                                                           @Param("transferId") String transferId);
}

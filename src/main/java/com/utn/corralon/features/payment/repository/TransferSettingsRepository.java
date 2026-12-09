package com.utn.corralon.features.payment.repository;

import com.utn.corralon.features.payment.entity.TransferSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferSettingsRepository extends JpaRepository<TransferSettingsEntity, Integer> {
}

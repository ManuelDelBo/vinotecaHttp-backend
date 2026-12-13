package com.utn.vinoteca.features.payment.repository;

import com.utn.vinoteca.features.payment.entity.TransferSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferSettingsRepository extends JpaRepository<TransferSettingsEntity, Integer> {
}

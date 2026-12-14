package com.utn.vinoteca.features.payment.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.payment.dto.TransferSettingsDTO;
import com.utn.vinoteca.features.payment.dto.TransferSettingsRequestDTO;
import com.utn.vinoteca.features.payment.entity.TransferSettingsEntity;
import com.utn.vinoteca.features.payment.repository.TransferSettingsRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Datos de cobro por transferencia. Se leen de la base en cada uso: un cambio se aplica sin reiniciar. */
@Service
@RequiredArgsConstructor
public class TransferSettingsService {

    private final TransferSettingsRepository repository;
    private final UserRepository userRepository;

    /** Vacio mientras un administrador no los haya cargado. */
    @Transactional(readOnly = true)
    public Optional<TransferSettingsEntity> current() {
        return repository.findById(TransferSettingsEntity.SINGLE_ID);
    }

    @Transactional(readOnly = true)
    public TransferSettingsDTO get() {
        return current()
                .map(TransferSettingsService::toDTO)
                .orElseGet(() -> new TransferSettingsDTO(false, null, null, null, null, null, null));
    }

    /** No toca los pedidos existentes: cada uno conserva la copia de la cuenta que se le mostro. */
    @Transactional
    public TransferSettingsDTO update(TransferSettingsRequestDTO request, String username) {
        TransferSettingsEntity settings = current().orElseGet(TransferSettingsEntity::new);
        settings.setHolder(request.holder());
        settings.setBank(request.bank());
        settings.setCbu(request.cbu());
        settings.setAlias(request.alias());
        settings.setWhatsapp(request.whatsapp().replaceAll("\\D", ""));
        settings.setUpdatedAt(AppTime.now());
        settings.setUpdatedByUserId(userRepository.findByEmail(username).map(UserEntity::getId).orElse(null));
        return toDTO(repository.save(settings));
    }

    private static TransferSettingsDTO toDTO(TransferSettingsEntity s) {
        return new TransferSettingsDTO(true, s.getHolder(), s.getBank(), s.getCbu(), s.getAlias(), s.getWhatsapp(),
                s.getUpdatedAt());
    }
}

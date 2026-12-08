package com.utn.corralon.features.stockSettings;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Unica fuente del stock minimo: el frontend lo consulta, no lo define. */
@Service
@RequiredArgsConstructor
public class StockSettingsService {

    /** Valor si todavia no hay fila guardada (la V12 la crea con este mismo valor). */
    public static final int DEFAULT_LOW_STOCK_THRESHOLD = 10;

    private final StockSettingsRepository repository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public int lowStockThreshold() {
        return repository.findById(StockSettingsEntity.SINGLE_ID)
                .map(StockSettingsEntity::getLowStockThreshold)
                .orElse(DEFAULT_LOW_STOCK_THRESHOLD);
    }

    /** No toca las cantidades en stock: solo cambia a partir de cuando se avisa. */
    @Transactional
    public StockSettingsDTO update(int lowStockThreshold, String username) {
        StockSettingsEntity settings = repository.findById(StockSettingsEntity.SINGLE_ID)
                .orElseGet(StockSettingsEntity::new);
        settings.setLowStockThreshold(lowStockThreshold);
        settings.setUpdatedAt(AppTime.now());
        settings.setUpdatedByUserId(userRepository.findByEmail(username).map(UserEntity::getId).orElse(null));
        repository.save(settings);
        return new StockSettingsDTO(lowStockThreshold);
    }
}

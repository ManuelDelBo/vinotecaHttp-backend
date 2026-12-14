package com.utn.vinoteca.features.cost.dto;

import java.util.List;

/**
 * @param cost                  costo inicial, origen y promedio actual
 * @param initialCostUserName   quien cargo el costo inicial
 * @param entries               ingresos y ajustes, del mas reciente al mas antiguo
 */
public record CostHistoryDTO(VariantCostDTO cost, String initialCostUserName, List<CostHistoryEntryDTO> entries) {
}

package com.utn.corralon.features.cost;

import com.utn.corralon.features.cost.dto.CostHistoryDTO;
import com.utn.corralon.features.cost.dto.VariantCostDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/costs")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('COST_READ')")
@Tag(name = "Costs", description = "Costos de compra (personal interno, sin ganancias ni margenes)")
public class CostController {

    private final CostService costService;

    @GetMapping("/variants")
    @Operation(summary = "Costos por variante", description = "Costo inicial, costo promedio y origen")
    public ResponseEntity<List<VariantCostDTO>> getVariantCosts() {
        return ResponseEntity.ok(costService.getVariantCosts());
    }

    @GetMapping("/variants/{variantId}")
    @Operation(summary = "Costo de una variante")
    public ResponseEntity<VariantCostDTO> getVariantCost(@PathVariable UUID variantId) {
        return ResponseEntity.ok(costService.getVariantCost(variantId));
    }

    @GetMapping("/variants/{variantId}/history")
    @Operation(summary = "Historial de ingresos", description = "Costo inicial, compras y ajustes de una variante")
    public ResponseEntity<CostHistoryDTO> getHistory(@PathVariable UUID variantId) {
        return ResponseEntity.ok(costService.getHistory(variantId));
    }
}

package com.utn.vinoteca.features.campaign.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CampaignSlugTest {

    @Test
    void lowercasesRemovesAccentsAndJoinsWithHyphens() {
        assertThat(CampaignService.slugify("Fin de Semana Ñandú!")).isEqualTo("fin-de-semana-nandu");
    }

    @Test
    void trimsLeadingAndTrailingSeparators() {
        assertThat(CampaignService.slugify("  --Hot Sale 2026--  ")).isEqualTo("hot-sale-2026");
    }

    @Test
    void collapsesRepeatedSeparators() {
        assertThat(CampaignService.slugify("Black   &&   Friday")).isEqualTo("black-friday");
    }

    @Test
    void onlySymbolsGivesEmpty() {
        assertThat(CampaignService.slugify("¡¿?!")).isEmpty();
    }

    @Test
    void neverExceedsTheColumnLength() {
        assertThat(CampaignService.slugify("a".repeat(300))).hasSize(120);
    }
}

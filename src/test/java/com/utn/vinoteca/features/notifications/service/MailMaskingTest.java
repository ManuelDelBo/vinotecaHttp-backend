package com.utn.vinoteca.features.notifications.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailMaskingTest {

    @Test
    void keepsOnlyTheFirstLetterAndTheDomain() {
        assertThat(MailMasking.maskEmail("ana.perez@gmail.com")).isEqualTo("a***@gmail.com");
        assertThat(MailMasking.maskEmail("x@dominio.com.ar")).isEqualTo("x***@dominio.com.ar");
    }

    @Test
    void doesNotFailWithMissingOrMalformedValues() {
        assertThat(MailMasking.maskEmail(null)).isEqualTo("(vacio)");
        assertThat(MailMasking.maskEmail("  ")).isEqualTo("(vacio)");
        assertThat(MailMasking.maskEmail("sin-arroba")).isEqualTo("***");
        assertThat(MailMasking.maskEmail("@dominio.com")).isEqualTo("***");
    }
}

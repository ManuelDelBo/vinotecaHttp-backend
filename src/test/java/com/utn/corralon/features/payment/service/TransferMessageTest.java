package com.utn.corralon.features.payment.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransferMessageTest {

    @Test
    void theLink_carriesOnlyTheOrderNumberAndTheAmount() {
        UUID order = UUID.fromString("abcdef12-0000-0000-0000-000000000000");

        URI uri = URI.create(TransferMessage.whatsappUrl("2235580912", order, new BigDecimal("12345.5")));

        assertThat(uri.getHost()).isEqualTo("wa.me");
        assertThat(uri.getPath()).isEqualTo("/5492235580912");
        assertThat(uri.getQuery())
                .isEqualTo("text=Hola, te envío el comprobante de la transferencia del pedido #ABCDEF12 por $12.345,50.");
    }

    @Test
    void aNumberWithCountryCode_isKeptAsIs() {
        assertThat(TransferMessage.international("5492235580912")).isEqualTo("5492235580912");
    }
}

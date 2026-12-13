package com.utn.vinoteca.features.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Copia de la cuenta que se le mostro al cliente de un pedido. Se toma la primera vez que elige transferencia y no
 * cambia aunque despues se modifiquen los datos de cobro. NULL: el pedido nunca eligio transferencia.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Embeddable
public class TransferAccount {

    @Column(name = "transfer_holder", length = 100)
    private String holder;

    @Column(name = "transfer_bank", length = 100)
    private String bank;

    @Column(name = "transfer_cbu", length = 22)
    private String cbu;

    @Column(name = "transfer_alias", length = 20)
    private String alias;
}

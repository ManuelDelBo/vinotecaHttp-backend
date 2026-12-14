package com.utn.vinoteca.features.payment.service;


import com.utn.vinoteca.features.payment.dto.TransferInstructionsDTO;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.features.payment.dto.PaymentRequestDTO;
import com.utn.vinoteca.features.payment.dto.PaymentResponseDTO;

import java.util.UUID;

public interface IPaymentService {

    PaymentResponseDTO pay(
            PaymentRequestDTO request,
            String username,
            boolean isAdmin
    );

    PaymentResponseDTO getByOrderId(
            UUID orderId,
            String username,
            boolean isAdmin
    );

    /**
     * Confirma que el dinero ingreso. Unico camino para que un pedido quede PAID. Sin endpoint todavia: lo van a usar
     * la confirmacion manual y el webhook, que son los que validan quien confirma.
     */
    PaymentResolution approve(UUID orderId);

    /** El cliente avisa que transfirio. No aprueba ni cambia plazos; repetirlo no hace nada. */
    PaymentResponseDTO declareTransfer(UUID orderId, String username, boolean isAdmin);

    /** Da de baja el intento de transferencia pendiente, sin tocar el pedido. No se puede si ya se declaro. */
    PaymentResponseDTO cancelTransfer(UUID orderId, String username, boolean isAdmin);

    /** Datos para transferir, solo mientras el pedido tiene una transferencia pendiente y vigente. */
    TransferInstructionsDTO getTransferInstructions(UUID orderId, String username, boolean canReadAny);

    PaymentResolution reject(UUID orderId);

    /**
     * Cobro de Mercado Pago ya verificado contra el pedido. Se aplica aunque el plazo haya vencido, mientras el pedido
     * siga pendiente (conserva su stock). Un pedido cancelado no revive.
     */
    PaymentResolution approveMercadoPago(UUID orderId);

    /**
     * Aceptacion por el personal de un cobro que no se aplico solo. Quien llama ya bloqueo el pedido y, si estaba
     * cancelado, volvio a reservar su stock.
     */
    void acceptReviewedCharge(UUID orderId);
}

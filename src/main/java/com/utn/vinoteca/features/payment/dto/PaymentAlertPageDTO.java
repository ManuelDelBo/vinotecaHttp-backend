package com.utn.vinoteca.features.payment.dto;

import java.util.List;

public record PaymentAlertPageDTO(List<PaymentAlertDTO> content, int page, int totalPages, long totalElements) {
}

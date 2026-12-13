package com.utn.vinoteca.features.payment.dto;

import java.util.List;

public record PaymentPageDTO(List<PaymentOperationDTO> content, int page, int totalPages, long totalElements) {
}

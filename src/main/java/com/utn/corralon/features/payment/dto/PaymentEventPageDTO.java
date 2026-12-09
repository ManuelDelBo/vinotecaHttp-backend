package com.utn.corralon.features.payment.dto;

import java.util.List;

public record PaymentEventPageDTO(List<PaymentEventDTO> content, int page, int totalPages, long totalElements) {
}

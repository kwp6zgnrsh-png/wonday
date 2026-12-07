package com.wonday.farm.salary.payment.dto;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;

/* kwp6zgnrsh */
public record SalaryPaymentResponse(long paymentId, long workAssignmentId, long amount, String currency, Status status,
									OffsetDateTime workCompletedAt, @Nullable OffsetDateTime requestedAt,
									@Nullable OffsetDateTime paidAt) {
}
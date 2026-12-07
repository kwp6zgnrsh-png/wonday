package com.wonday.wonbankapi.onewon.dto;

import java.time.OffsetDateTime;
import org.jspecify.annotations.Nullable;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;

/* kwp6zgnrsh */
public record OneWonRecoveryResponse(String verificationRef, Status status, OffsetDateTime expiresAt,
	@Nullable OneWonConfirmResponse confirmation) {
}

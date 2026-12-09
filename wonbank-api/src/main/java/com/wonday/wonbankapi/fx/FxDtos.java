package com.wonday.wonbankapi.fx;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public final class FxDtos {
    private FxDtos() { }
    public record OpenRequest(String requestRef) { }
    public record OpenResponse(String requestRef, String accountRef, String bankCode, String maskedAccountNumber, String currency) { }
    public record QuoteRequest(String sourceAccountRef, String destinationAccountRef, String amount) { }
    public record QuoteResponse(String quoteRef, String sourceAccountRef, String destinationAccountRef,
        String sourceCurrency, String destinationCurrency, String debitAmount, String creditAmount,
        String krwPerUsd, LocalDate rateDate, OffsetDateTime expiresAt, String fee) { }
    public record ExchangeRequest(String requestRef, String quoteRef) { }
    public record TransferRequest(String requestRef, String sourceAccountRef, String destinationAccountNumber, String amount) { }
    public record OperationResponse(String requestRef, String transactionRef, String kind, String sourceAccountRef,
        String destinationLastFour, String sourceCurrency, String destinationCurrency, String debitAmount,
        String creditAmount, String quoteRef, OffsetDateTime completedAt) { }
}

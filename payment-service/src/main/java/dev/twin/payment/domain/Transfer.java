package dev.twin.payment.domain;

import java.math.BigDecimal;

/** One credit transfer ({@code CdtTrfTxInf}). The amount keeps the exact scale written in the file. */
public record Transfer(
        String endToEndId,
        BigDecimal amount,
        String currency,
        String creditorName,
        String creditorIban,
        String creditorBic,
        String remittanceInformation) {}

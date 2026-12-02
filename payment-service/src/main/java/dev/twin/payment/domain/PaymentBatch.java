package dev.twin.payment.domain;

import java.time.LocalDate;
import java.util.List;

/** One {@code PmtInf} block: a debtor paying several creditors on one requested execution date. */
public record PaymentBatch(
        String paymentInformationId,
        LocalDate requestedExecutionDate,
        boolean urgent,
        String debtorName,
        String debtorIban,
        String debtorBic,
        List<Transfer> transfers) {}

package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The outcome for one transfer. An accepted transfer has a fee and an execution date; a rejected one has a reason.
 *
 * @param paymentInformationId the batch it came from, so the report can group transfers the way the file did
 */
public record TransferResult(
        String paymentInformationId,
        String endToEndId,
        Status status,
        RejectReason reason,
        BigDecimal fee,
        String currency,
        LocalDate executionDate) {

    static TransferResult accepted(PaymentBatch batch, Transfer transfer, BigDecimal fee, LocalDate executionDate) {
        return new TransferResult(
                batch.paymentInformationId(),
                transfer.endToEndId(),
                Status.ACCP,
                null,
                fee,
                transfer.currency(),
                executionDate);
    }

    static TransferResult rejected(PaymentBatch batch, Transfer transfer, RejectReason reason) {
        return new TransferResult(
                batch.paymentInformationId(),
                transfer.endToEndId(),
                Status.RJCT,
                reason,
                null,
                transfer.currency(),
                null);
    }
}

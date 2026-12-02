package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * One pain.001 file: a group header and one or more batches.
 *
 * @param numberOfTransactions kept as the raw text from the file, so a value that is not a number is reported as a
 *     mismatch (AM18) instead of failing the whole request
 */
public record PaymentFile(
        String messageId, String numberOfTransactions, BigDecimal controlSum, List<PaymentBatch> batches) {

    public List<Transfer> transfers() {
        return batches.stream().flatMap(batch -> batch.transfers().stream()).toList();
    }
}

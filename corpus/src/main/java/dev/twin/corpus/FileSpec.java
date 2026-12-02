package dev.twin.corpus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A pain.001 file before it is rendered to XML. Deliberately mutable: every scenario is "build a valid file, then
 * change one thing", and a plain field assignment is the clearest way to write that change.
 */
final class FileSpec {

    String messageId;
    Instant receivedAt;
    final List<Batch> batches = new ArrayList<>();
    boolean includeControlSum = true;
    /** Non-zero makes NbOfTxs wrong on purpose (AM18). */
    int numberOfTransactionsDelta;
    /** Non-zero makes CtrlSum wrong on purpose (AM10). */
    BigDecimal controlSumDelta = BigDecimal.ZERO;

    List<Transfer> transfers() {
        return batches.stream().flatMap(b -> b.transfers.stream()).toList();
    }

    record Company(String name, String iban, String bic) {}

    static final class Batch {
        String id;
        LocalDate requestedDate;
        boolean urgent;
        Company debtor;
        final List<Transfer> transfers = new ArrayList<>();
    }

    static final class Transfer {
        String endToEndId;
        /** Kept as text so a scenario can write exactly "1500.50" or "0.00". */
        String amount;

        String currency;
        String creditorName;
        String creditorIban;
        String creditorBic;
        String remittance;
    }
}

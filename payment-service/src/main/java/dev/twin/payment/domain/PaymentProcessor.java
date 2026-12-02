package dev.twin.payment.domain;

import dev.twin.payment.store.ProcessedMessages;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Runs the processing pipeline from the architecture document, in its order: duplicate file, group header checks,
 * then each transfer (account and amount rules, execution date, fee).
 */
@Service
public class PaymentProcessor {

    private final ProcessedMessages processedMessages;
    private final TransferValidator validator;
    private final ExecutionDates executionDates;
    private final FeeCalculator fees;

    public PaymentProcessor(
            ProcessedMessages processedMessages,
            TransferValidator validator,
            ExecutionDates executionDates,
            FeeCalculator fees) {
        this.processedMessages = processedMessages;
        this.validator = validator;
        this.executionDates = executionDates;
        this.fees = fees;
    }

    /** @param receivedAt when the file arrived: it decides "today" and the cut-off */
    public ProcessingResult process(PaymentFile file, Instant receivedAt) {
        // Every MsgId received is recorded, even if the file is then rejected: a corrected file needs a new MsgId.
        if (!processedMessages.recordIfNew(file.messageId(), receivedAt)) {
            return ProcessingResult.rejectedGroup(file, RejectReason.AM05);
        }
        List<Transfer> transfers = file.transfers();
        if (!countMatches(file.numberOfTransactions(), transfers.size())) {
            return ProcessingResult.rejectedGroup(file, RejectReason.AM18);
        }
        // CtrlSum is optional in pain.001; when present it must equal the sum of all amounts exactly.
        if (file.controlSum() != null && file.controlSum().compareTo(sum(transfers)) != 0) {
            return ProcessingResult.rejectedGroup(file, RejectReason.AM10);
        }

        List<TransferResult> results = new ArrayList<>();
        for (PaymentBatch batch : file.batches()) {
            var date = executionDates.decide(batch.requestedExecutionDate(), receivedAt);
            for (Transfer transfer : batch.transfers()) {
                Optional<RejectReason> reason =
                        validator.validate(batch, transfer).or(() -> Optional.ofNullable(date.rejection()));
                if (reason.isPresent()) {
                    results.add(TransferResult.rejected(batch, transfer, reason.get()));
                } else {
                    var fee = fees.fee(transfer, batch.urgent());
                    results.add(TransferResult.accepted(batch, transfer, fee, date.effectiveDate()));
                }
            }
        }
        return ProcessingResult.of(file, results);
    }

    /** NbOfTxs is numeric text ("3", or "03"); anything that is not a number cannot match. */
    private static boolean countMatches(String declared, int actual) {
        if (declared == null || !declared.strip().matches("[0-9]{1,15}")) {
            return false;
        }
        return Long.parseLong(declared.strip()) == actual;
    }

    private static BigDecimal sum(List<Transfer> transfers) {
        return transfers.stream().map(Transfer::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

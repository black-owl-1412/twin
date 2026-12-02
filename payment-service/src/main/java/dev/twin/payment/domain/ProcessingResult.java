package dev.twin.payment.domain;

import java.util.List;

/**
 * The outcome for a whole file. When the file fails a group check (duplicate, wrong count, wrong sum) the group is
 * rejected with {@code groupReason} and no transfer is looked at, so {@code transfers} is empty.
 */
public record ProcessingResult(
        PaymentFile file, Status groupStatus, RejectReason groupReason, List<TransferResult> transfers) {

    static ProcessingResult rejectedGroup(PaymentFile file, RejectReason reason) {
        return new ProcessingResult(file, Status.RJCT, reason, List.of());
    }

    static ProcessingResult of(PaymentFile file, List<TransferResult> transfers) {
        long accepted =
                transfers.stream().filter(t -> t.status() == Status.ACCP).count();
        Status status;
        if (accepted == transfers.size()) {
            status = Status.ACCP;
        } else if (accepted == 0) {
            status = Status.RJCT;
        } else {
            status = Status.PART;
        }
        return new ProcessingResult(file, status, null, transfers);
    }
}

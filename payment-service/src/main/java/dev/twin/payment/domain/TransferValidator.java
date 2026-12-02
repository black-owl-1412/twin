package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Checks one transfer and returns the reason it is rejected, if any.
 *
 * <p>The checks run in a fixed order and the first failure wins: accounts, banks, currency, amount. The order is
 * part of the behaviour: a transfer with both a bad IBAN and a bad amount is always reported as AC01.
 */
@Component
public class TransferValidator {

    private final PaymentProperties properties;

    public TransferValidator(PaymentProperties properties) {
        this.properties = properties;
    }

    public Optional<RejectReason> validate(PaymentBatch batch, Transfer transfer) {
        if (!Iban.isValid(batch.debtorIban()) || !Iban.isValid(transfer.creditorIban())) {
            return Optional.of(RejectReason.AC01);
        }
        if (!Bic.isValid(batch.debtorBic()) || !Bic.isValid(transfer.creditorBic())) {
            return Optional.of(RejectReason.RC01);
        }
        Integer minorUnits = properties.minorUnitsByCurrency().get(transfer.currency());
        if (minorUnits == null) {
            return Optional.of(RejectReason.AM03);
        }
        if (!isValidAmount(transfer.amount(), minorUnits)) {
            return Optional.of(RejectReason.AM12);
        }
        return Optional.empty();
    }

    /**
     * Positive, not above the limit, and no more decimals than the currency has. Trailing zeros don't count:
     * {@code 100.00 JPY} is 100 yen and is accepted, {@code 100.50 JPY} is not.
     */
    private boolean isValidAmount(BigDecimal amount, int minorUnits) {
        return amount.signum() > 0
                && amount.compareTo(properties.maxAmount()) <= 0
                && amount.stripTrailingZeros().scale() <= minorUnits;
    }
}

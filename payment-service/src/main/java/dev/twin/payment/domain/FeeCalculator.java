package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Fee for one accepted transfer, from the per-currency rules in {@code payment.fees}:
 *
 * <pre>fee = clamp(amount × rate, min, max) + (urgent ? urgentSurcharge : 0), rounded HALF_EVEN</pre>
 *
 * <p>HALF_EVEN (banker's rounding) sends exact halves to the even digit: 12.345 becomes 12.34 and 12.375 becomes
 * 12.38. Over many fees this has no upward bias, unlike HALF_UP. The result has the currency's decimal places, so a
 * EUR fee of zero is {@code 0.00} and a JPY fee has no decimals.
 */
@Component
public class FeeCalculator {

    /** How one currency is charged. EUR is a flat 0 with a surcharge for urgent payments; others are a percentage. */
    public record FeeRule(BigDecimal rate, BigDecimal min, BigDecimal max, BigDecimal urgentSurcharge) {}

    private final Map<String, FeeRule> rules;
    private final Map<String, Integer> minorUnits;

    public FeeCalculator(PaymentProperties properties) {
        this.rules = properties.fees();
        this.minorUnits = properties.minorUnitsByCurrency();
        // Fail at startup, not on the first payment: every accepted currency needs a fee rule.
        for (String currency : minorUnits.keySet()) {
            if (!rules.containsKey(currency)) {
                throw new IllegalStateException("no fee rule for accepted currency " + currency);
            }
        }
    }

    public BigDecimal fee(Transfer transfer, boolean urgent) {
        FeeRule rule = rules.get(transfer.currency());
        BigDecimal fee = transfer.amount().multiply(rule.rate());
        fee = fee.max(rule.min()).min(rule.max());
        if (urgent) {
            fee = fee.add(rule.urgentSurcharge());
        }
        return fee.setScale(minorUnits.get(transfer.currency()), RoundingMode.HALF_EVEN);
    }
}

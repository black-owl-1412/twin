package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Business settings from {@code application.yml} under {@code payment.*}. Keeping them in configuration makes a rule
 * change (a new currency, a new limit, a new holiday) a reviewable one-line diff.
 *
 * @param minorUnitsByCurrency allowed currencies and how many decimals each one has (EUR 2, JPY 0)
 * @param maxAmount the largest amount accepted for one transfer, in any currency
 * @param cutoffTime files received at or after this time execute on the next business day
 * @param cutoffZone the time zone of the cut-off; never the server's default zone
 * @param holidays days with no execution besides weekends (TARGET2 closing days)
 * @param fees how each accepted currency is charged
 */
@ConfigurationProperties("payment")
public record PaymentProperties(
        Map<String, Integer> minorUnitsByCurrency,
        BigDecimal maxAmount,
        LocalTime cutoffTime,
        ZoneId cutoffZone,
        List<LocalDate> holidays,
        Map<String, FeeCalculator.FeeRule> fees) {}

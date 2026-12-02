package dev.twin.payment.domain;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Business settings from {@code application.yml} under {@code payment.*}. Keeping them in configuration makes a rule
 * change (a new currency, a new limit) a reviewable one-line diff.
 *
 * @param minorUnitsByCurrency allowed currencies and how many decimals each one has (EUR 2, JPY 0)
 * @param maxAmount the largest amount accepted for one transfer, in any currency
 */
@ConfigurationProperties("payment")
public record PaymentProperties(Map<String, Integer> minorUnitsByCurrency, BigDecimal maxAmount) {}

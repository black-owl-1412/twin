package dev.twin.payment.domain;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;

/**
 * IBAN check (ISO 13616): known country, expected length for that country, and the mod-97 checksum.
 *
 * <p>The checksum works like this: move the first four characters to the end, replace each letter with two digits
 * (A=10 ... Z=35), and read the result as one big number. A valid IBAN leaves a remainder of 1 when divided by 97.
 */
public final class Iban {

    /** Lengths per country for the countries this service accepts (SEPA members used in the corpus). */
    static final Map<String, Integer> LENGTH_BY_COUNTRY = Map.ofEntries(
            Map.entry("AT", 20),
            Map.entry("BE", 16),
            Map.entry("CH", 21),
            Map.entry("DE", 22),
            Map.entry("DK", 18),
            Map.entry("ES", 24),
            Map.entry("FI", 18),
            Map.entry("FR", 27),
            Map.entry("GB", 22),
            Map.entry("IE", 22),
            Map.entry("IT", 27),
            Map.entry("LU", 20),
            Map.entry("NL", 18),
            Map.entry("PT", 25),
            Map.entry("SE", 24));

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    private Iban() {}

    /** Removes spaces and upper-cases, so "fr76 3000 ..." and "FR763000..." are the same IBAN. */
    public static String normalise(String iban) {
        return iban == null ? null : iban.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValid(String rawIban) {
        String iban = normalise(rawIban);
        if (iban == null || iban.length() < 4 || !iban.chars().allMatch(Character::isLetterOrDigit)) {
            return false;
        }
        Integer expectedLength = LENGTH_BY_COUNTRY.get(iban.substring(0, 2));
        if (expectedLength == null || iban.length() != expectedLength) {
            return false;
        }
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        StringBuilder digits = new StringBuilder();
        for (char c : rearranged.toCharArray()) {
            // Character.digit with radix 36 maps '0'-'9' to 0-9 and 'A'-'Z' to 10-35.
            digits.append(Character.digit(c, 36));
        }
        return new BigInteger(digits.toString()).mod(NINETY_SEVEN).intValue() == 1;
    }
}

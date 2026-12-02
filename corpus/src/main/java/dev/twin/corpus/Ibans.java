package dev.twin.corpus;

import java.math.BigInteger;
import java.util.Map;
import java.util.Random;

/**
 * Makes valid IBANs, and valid-looking ones that are broken on purpose.
 *
 * <p>The BBAN (the part after the check digits) is random digits of the right length. The payment service checks
 * the country length and the mod-97 checksum, not each country's internal BBAN layout, so this is enough.
 */
final class Ibans {

    static final Map<String, Integer> LENGTH_BY_COUNTRY =
            Map.of("FR", 27, "DE", 22, "ES", 24, "IT", 27, "NL", 18, "BE", 16, "GB", 22, "AT", 20, "LU", 20, "PT", 25);

    private Ibans() {}

    /** Check digits = 98 - (BBAN + country + "00" read as a number, mod 97): the ISO 13616 rule. */
    static String generate(String country, Random random) {
        int bbanLength = LENGTH_BY_COUNTRY.get(country) - 4;
        StringBuilder bban = new StringBuilder();
        for (int i = 0; i < bbanLength; i++) {
            bban.append(random.nextInt(10));
        }
        int check = 98 - mod97(bban + country + "00");
        return country + String.format("%02d", check) + bban;
    }

    /** Changes the last digit. Mod-97 detects every single-digit change, so the result is always invalid. */
    static String breakChecksum(String iban) {
        int last = iban.charAt(iban.length() - 1) - '0';
        return iban.substring(0, iban.length() - 1) + (last + 1) % 10;
    }

    /** The printed form, in groups of four: "FR76 3000 6000 ...". */
    static String printFormat(String iban) {
        return iban.replaceAll("(.{4})(?!$)", "$1 ");
    }

    private static int mod97(String text) {
        StringBuilder digits = new StringBuilder();
        for (char c : text.toCharArray()) {
            digits.append(Character.digit(c, 36));
        }
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue();
    }
}

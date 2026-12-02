package dev.twin.payment.domain;

import java.util.regex.Pattern;

/**
 * BIC format check (ISO 9362): 4 letters for the bank, 2 for the country, 2 letters or digits for the location, and an
 * optional 3-character branch code. Upper case only, as the standard defines it: unlike IBANs, BICs are not
 * normalised, so a lower-case BIC is rejected.
 */
public final class Bic {

    private static final Pattern FORMAT = Pattern.compile("[A-Z]{4}[A-Z]{2}[A-Z0-9]{2}([A-Z0-9]{3})?");

    private Bic() {}

    public static boolean isValid(String bic) {
        return bic != null && FORMAT.matcher(bic).matches();
    }
}

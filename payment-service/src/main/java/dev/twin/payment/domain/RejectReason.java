package dev.twin.payment.domain;

/** ISO 20022 external status reason codes used in the pain.002 report. */
public enum RejectReason {
    AC01("Incorrect account number"),
    RC01("Bank identifier incorrect"),
    AM03("Currency not allowed"),
    AM05("Duplicate file"),
    AM10("Control sum does not match"),
    AM12("Invalid amount"),
    AM18("Number of transactions does not match"),
    DT01("Invalid execution date");

    private final String description;

    RejectReason(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}

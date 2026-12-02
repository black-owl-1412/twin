package dev.twin.payment.domain;

/** ISO 20022 status codes. A transaction is ACCP or RJCT; a group can also be PART (some accepted, some not). */
public enum Status {
    ACCP,
    RJCT,
    PART
}

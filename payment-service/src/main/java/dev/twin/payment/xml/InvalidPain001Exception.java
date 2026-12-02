package dev.twin.payment.xml;

/** The request body is not a pain.001 file we can read. Mapped to HTTP 400. */
public class InvalidPain001Exception extends RuntimeException {

    public InvalidPain001Exception(String message) {
        super(message);
    }
}

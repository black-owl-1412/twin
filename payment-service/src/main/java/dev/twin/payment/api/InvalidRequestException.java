package dev.twin.payment.api;

/** A request we refuse for a reason other than its XML body. Mapped to HTTP 400. */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}

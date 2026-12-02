package dev.twin.payment.api;

import dev.twin.payment.xml.InvalidPain001Exception;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * A file we cannot read is a client error (400). A file we can read but whose payments break the rules is not an
 * error: it gets a 200 with a pain.002 that rejects those payments.
 */
@RestControllerAdvice
public class ErrorHandler {

    @ExceptionHandler({InvalidPain001Exception.class, InvalidRequestException.class})
    public ProblemDetail badRequest(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}

package dev.twin.payment.api;

import dev.twin.payment.domain.PaymentProcessor;
import dev.twin.payment.xml.Pain001Parser;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentController {

    private final Pain001Parser parser;
    private final PaymentProcessor processor;

    public PaymentController(Pain001Parser parser, PaymentProcessor processor) {
        this.parser = parser;
        this.processor = processor;
    }

    // Temporary response until the pain.002 report exists (story S1.8).
    @PostMapping(path = "/payments", consumes = MediaType.APPLICATION_XML_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    public String submit(@RequestBody byte[] pain001) {
        var result = processor.process(parser.parse(pain001));
        return result.groupStatus() + (result.groupReason() == null ? "" : " " + result.groupReason());
    }
}

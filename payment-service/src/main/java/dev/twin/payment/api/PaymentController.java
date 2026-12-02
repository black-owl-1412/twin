package dev.twin.payment.api;

import dev.twin.payment.domain.PaymentProcessor;
import dev.twin.payment.xml.Pain001Parser;
import dev.twin.payment.xml.Pain002Writer;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /payments}: a pain.001 file in, its pain.002 status report out. */
@RestController
public class PaymentController {

    private final Pain001Parser parser;
    private final PaymentProcessor processor;
    private final Pain002Writer writer;

    public PaymentController(Pain001Parser parser, PaymentProcessor processor, Pain002Writer writer) {
        this.parser = parser;
        this.processor = processor;
        this.writer = writer;
    }

    @PostMapping(
            path = "/payments",
            consumes = MediaType.APPLICATION_XML_VALUE,
            produces = MediaType.APPLICATION_XML_VALUE)
    public byte[] submit(@RequestBody byte[] pain001) {
        return writer.write(processor.process(parser.parse(pain001)));
    }
}

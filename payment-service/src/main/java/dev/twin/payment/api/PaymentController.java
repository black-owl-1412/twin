package dev.twin.payment.api;

import dev.twin.payment.domain.PaymentProcessor;
import dev.twin.payment.xml.Pain001Parser;
import dev.twin.payment.xml.Pain002Writer;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /payments}: a pain.001 file in, its pain.002 status report out.
 *
 * <p>The file's receipt time is normally "now" from the clock. In replay mode ({@code payment.replay.enabled=true},
 * used only by twin runs) the caller sends the original receipt time in {@value #RECEIVED_AT}, so a replayed corpus
 * exercises the cut-off at the times it was designed for. Outside replay mode the header is refused: a client must
 * never choose its own receipt time to beat the cut-off.
 */
@RestController
public class PaymentController {

    static final String RECEIVED_AT = "X-Received-At";

    private final Pain001Parser parser;
    private final PaymentProcessor processor;
    private final Pain002Writer writer;
    private final Clock clock;
    private final boolean replayMode;

    public PaymentController(
            Pain001Parser parser,
            PaymentProcessor processor,
            Pain002Writer writer,
            Clock clock,
            @Value("${payment.replay.enabled:false}") boolean replayMode) {
        this.parser = parser;
        this.processor = processor;
        this.writer = writer;
        this.clock = clock;
        this.replayMode = replayMode;
    }

    @PostMapping(
            path = "/payments",
            consumes = MediaType.APPLICATION_XML_VALUE,
            produces = MediaType.APPLICATION_XML_VALUE)
    public byte[] submit(
            @RequestBody byte[] pain001, @RequestHeader(name = RECEIVED_AT, required = false) String header) {
        Instant receivedAt = receivedAt(header);
        return writer.write(processor.process(parser.parse(pain001), receivedAt));
    }

    private Instant receivedAt(String header) {
        if (header == null) {
            return clock.instant();
        }
        if (!replayMode) {
            throw new InvalidRequestException(RECEIVED_AT + " is only accepted in replay mode");
        }
        try {
            return Instant.parse(header);
        } catch (DateTimeParseException e) {
            throw new InvalidRequestException(RECEIVED_AT + " must be an ISO-8601 instant, e.g. 2026-03-02T10:00:00Z");
        }
    }
}

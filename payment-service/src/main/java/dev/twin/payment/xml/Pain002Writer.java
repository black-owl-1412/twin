package dev.twin.payment.xml;

import dev.twin.payment.domain.PaymentBatch;
import dev.twin.payment.domain.ProcessingResult;
import dev.twin.payment.domain.RejectReason;
import dev.twin.payment.domain.TransferResult;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import org.springframework.stereotype.Component;

/**
 * Writes the pain.002.001.10 status report for a processed file.
 *
 * <p>StAX writes elements in the order the code lists them, so this class reads like the XML it produces, and the
 * same result always gives the same bytes. Only the report's own MsgId is random; CreDtTm comes from the clock, so it
 * is fixed in tests and twin runs.
 *
 * <p>Layout: one {@code OrgnlPmtInfAndSts} per batch of the original file, one {@code TxInfAndSts} per transfer.
 * Accepted transfers carry the fee ({@code ChrgsInf/Amt}) and {@code EXEC_DATE=yyyy-MM-dd} in
 * {@code StsRsnInf/AddtlInf}; rejected ones carry the reason code. {@code ChrgsInf} leaves out the charging agent
 * that the full schema requires: a documented simplification.
 */
@Component
public class Pain002Writer {

    static final String NAMESPACE = "urn:iso:std:iso:20022:tech:xsd:pain.002.001.10";

    private final Clock clock;

    public Pain002Writer(Clock clock) {
        this.clock = clock;
    }

    public byte[] write(ProcessingResult result) {
        var out = new ByteArrayOutputStream();
        try {
            XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out, "UTF-8");
            var w = new IndentingWriter(xml);
            xml.writeStartDocument("UTF-8", "1.0");
            w.start("Document");
            xml.writeDefaultNamespace(NAMESPACE);
            w.start("CstmrPmtStsRpt");
            writeHeader(w);
            writeGroupStatus(w, result);
            writeTransfers(w, result);
            w.end(); // CstmrPmtStsRpt
            w.end(); // Document
            xml.writeCharacters("\n"); // before writeEndDocument, which releases the writer's buffer
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IllegalStateException("could not write pain.002", e);
        }
        return out.toByteArray();
    }

    private void writeHeader(IndentingWriter w) throws XMLStreamException {
        w.start("GrpHdr");
        // Max35Text: "S" + 32 hex digits.
        w.element("MsgId", "S" + UUID.randomUUID().toString().replace("-", ""));
        w.element(
                "CreDtTm",
                DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(
                        clock.instant().truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC)));
        w.end();
    }

    private static void writeGroupStatus(IndentingWriter w, ProcessingResult result) throws XMLStreamException {
        var file = result.file();
        w.start("OrgnlGrpInfAndSts");
        w.element("OrgnlMsgId", file.messageId());
        w.element("OrgnlMsgNmId", "pain.001.001.09");
        w.element("OrgnlNbOfTxs", file.numberOfTransactions());
        w.element(
                "OrgnlCtrlSum",
                file.controlSum() == null ? null : file.controlSum().toPlainString());
        w.element("GrpSts", result.groupStatus().name());
        if (result.groupReason() != null) {
            writeReason(w, result.groupReason());
        }
        w.end();
    }

    private static void writeTransfers(IndentingWriter w, ProcessingResult result) throws XMLStreamException {
        if (result.transfers().isEmpty()) {
            return; // the group was rejected as a whole
        }
        // Results are in file order, batch by batch, so the next batch.transfers().size() results belong to it.
        int next = 0;
        for (PaymentBatch batch : result.file().batches()) {
            w.start("OrgnlPmtInfAndSts");
            w.element("OrgnlPmtInfId", batch.paymentInformationId());
            for (int i = 0; i < batch.transfers().size(); i++) {
                writeTransfer(w, result.transfers().get(next++));
            }
            w.end();
        }
    }

    private static void writeTransfer(IndentingWriter w, TransferResult tx) throws XMLStreamException {
        w.start("TxInfAndSts");
        w.element("OrgnlEndToEndId", tx.endToEndId());
        w.element("TxSts", tx.status().name());
        if (tx.reason() != null) {
            writeReason(w, tx.reason());
        } else {
            w.start("StsRsnInf");
            w.element("AddtlInf", "EXEC_DATE=" + tx.executionDate());
            w.end();
            w.start("ChrgsInf");
            w.amount("Amt", tx.currency(), tx.fee().toPlainString());
            w.end();
        }
        w.end();
    }

    private static void writeReason(IndentingWriter w, RejectReason reason) throws XMLStreamException {
        w.start("StsRsnInf");
        w.start("Rsn");
        w.element("Cd", reason.name());
        w.end();
        w.element("AddtlInf", reason.description());
        w.end();
    }

    /** Thin wrapper over StAX that indents by two spaces per level and skips elements with no value. */
    private static final class IndentingWriter {
        private final XMLStreamWriter xml;
        private int depth;

        IndentingWriter(XMLStreamWriter xml) {
            this.xml = xml;
        }

        void start(String name) throws XMLStreamException {
            newLine();
            xml.writeStartElement(name);
            depth++;
        }

        void end() throws XMLStreamException {
            depth--;
            newLine();
            xml.writeEndElement();
        }

        void element(String name, String text) throws XMLStreamException {
            if (text == null) {
                return;
            }
            newLine();
            xml.writeStartElement(name);
            xml.writeCharacters(text);
            xml.writeEndElement();
        }

        void amount(String name, String currency, String value) throws XMLStreamException {
            newLine();
            xml.writeStartElement(name);
            xml.writeAttribute("Ccy", currency);
            xml.writeCharacters(value);
            xml.writeEndElement();
        }

        private void newLine() throws XMLStreamException {
            xml.writeCharacters("\n" + "  ".repeat(depth));
        }
    }
}

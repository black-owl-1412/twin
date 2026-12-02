package dev.twin.corpus;

import dev.twin.corpus.FileSpec.Batch;
import dev.twin.corpus.FileSpec.Transfer;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Writes a {@link FileSpec} as pain.001.001.09 XML. A string builder is enough: the layout is fixed. */
final class Pain001Renderer {

    private final StringBuilder xml = new StringBuilder();
    private int depth;

    private Pain001Renderer() {}

    static String render(FileSpec file) {
        return new Pain001Renderer().document(file);
    }

    private String document(FileSpec file) {
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        open("Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:pain.001.001.09\"");
        open("CstmrCdtTrfInitn");
        header(file);
        for (Batch batch : file.batches) {
            batch(batch);
        }
        close("CstmrCdtTrfInitn");
        close("Document");
        return xml.toString();
    }

    private void header(FileSpec file) {
        var transfers = file.transfers();
        open("GrpHdr");
        element("MsgId", file.messageId);
        element("CreDtTm", DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(file.receivedAt.atOffset(ZoneOffset.UTC)));
        element("NbOfTxs", String.valueOf(transfers.size() + file.numberOfTransactionsDelta));
        if (file.includeControlSum) {
            BigDecimal sum =
                    transfers.stream().map(t -> new BigDecimal(t.amount)).reduce(BigDecimal.ZERO, BigDecimal::add);
            element("CtrlSum", sum.add(file.controlSumDelta).toPlainString());
        }
        open("InitgPty");
        element("Nm", file.batches.getFirst().debtor.name());
        close("InitgPty");
        close("GrpHdr");
    }

    private void batch(Batch batch) {
        open("PmtInf");
        element("PmtInfId", batch.id);
        element("PmtMtd", "TRF");
        element("NbOfTxs", String.valueOf(batch.transfers.size()));
        if (batch.urgent) {
            open("PmtTpInf");
            element("InstrPrty", "HIGH");
            close("PmtTpInf");
        }
        open("ReqdExctnDt");
        element("Dt", batch.requestedDate.toString());
        close("ReqdExctnDt");
        party("Dbtr", batch.debtor.name());
        account("DbtrAcct", batch.debtor.iban());
        agent("DbtrAgt", batch.debtor.bic());
        for (Transfer tx : batch.transfers) {
            transfer(tx);
        }
        close("PmtInf");
    }

    private void transfer(Transfer tx) {
        open("CdtTrfTxInf");
        open("PmtId");
        element("EndToEndId", tx.endToEndId);
        close("PmtId");
        open("Amt");
        line("<InstdAmt Ccy=\"" + escape(tx.currency) + "\">" + escape(tx.amount) + "</InstdAmt>");
        close("Amt");
        agent("CdtrAgt", tx.creditorBic);
        party("Cdtr", tx.creditorName);
        account("CdtrAcct", tx.creditorIban);
        open("RmtInf");
        element("Ustrd", tx.remittance);
        close("RmtInf");
        close("CdtTrfTxInf");
    }

    private void party(String tag, String name) {
        open(tag);
        element("Nm", name);
        close(tag);
    }

    private void account(String tag, String iban) {
        open(tag);
        open("Id");
        element("IBAN", iban);
        close("Id");
        close(tag);
    }

    private void agent(String tag, String bic) {
        open(tag);
        open("FinInstnId");
        element("BICFI", bic);
        close("FinInstnId");
        close(tag);
    }

    /** {@code startTag} may carry attributes, e.g. the namespace on Document. */
    private void open(String startTag) {
        line("<" + startTag + ">");
        depth++;
    }

    private void close(String tag) {
        depth--;
        line("</" + tag + ">");
    }

    private void element(String tag, String text) {
        line("<" + tag + ">" + escape(text) + "</" + tag + ">");
    }

    private void line(String content) {
        xml.append("  ".repeat(depth)).append(content).append('\n');
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}

package dev.twin.diff;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The input fields behind a report path: the report's {@code OrgnlPmtInfAndSts[i]/TxInfAndSts[j]} is the input's
 * {@code PmtInf[i]/CdtTrfTxInf[j]}, because the service reports batches and transfers in file order. A group-level
 * path (no transaction) gets the file's header fields instead.
 */
public final class InputContext {

    private InputContext() {}

    /**
     * @param input the pain.001 flattened without an ignore list, so MsgId is there
     */
    public static Map<String, String> of(Map<String, String> input, Instant receivedAt, String reportPath) {
        Map<String, String> context = new LinkedHashMap<>();
        context.put("receivedAt", receivedAt.toString());
        int batch = Paths.indexOf(reportPath, "OrgnlPmtInfAndSts");
        int tx = Paths.indexOf(reportPath, "TxInfAndSts");
        if (batch == 0) {
            copy(input, "GrpHdr/MsgId", context, "msgId");
            copy(input, "GrpHdr/NbOfTxs", context, "numberOfTransactions");
            copy(input, "GrpHdr/CtrlSum", context, "controlSum");
            return context;
        }
        String b = "PmtInf[" + batch + "]/";
        copy(input, b + "ReqdExctnDt/Dt", context, "requestedDate");
        copy(input, b + "PmtTpInf/InstrPrty", context, "priority");
        if (tx > 0) {
            String t = b + "CdtTrfTxInf[" + tx + "]/";
            copy(input, t + "PmtId/EndToEndId", context, "endToEndId");
            copy(input, t + "Amt/InstdAmt", context, "amount");
            copy(input, t + "Amt/InstdAmt/@Ccy", context, "currency");
            copy(input, t + "CdtrAcct/Id/IBAN", context, "creditorIban");
            copy(input, t + "CdtrAgt/FinInstnId/BICFI", context, "creditorBic");
        }
        return context;
    }

    private static void copy(Map<String, String> from, String path, Map<String, String> to, String name) {
        String value = from.get(path);
        if (value != null) {
            to.put(name, value);
        }
    }
}

package dev.twin.diff;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InputContextTest {

    private static final Instant RECEIVED = Instant.parse("2026-03-27T15:00:00Z");

    private static final Map<String, String> INPUT = Map.of(
            "GrpHdr/MsgId", "MSG-1",
            "GrpHdr/NbOfTxs", "3",
            "PmtInf[2]/ReqdExctnDt/Dt", "2026-03-27",
            "PmtInf[2]/PmtTpInf/InstrPrty", "HIGH",
            "PmtInf[2]/CdtTrfTxInf[1]/PmtId/EndToEndId", "E2E-7",
            "PmtInf[2]/CdtTrfTxInf[1]/Amt/InstdAmt", "8230.00",
            "PmtInf[2]/CdtTrfTxInf[1]/Amt/InstdAmt/@Ccy", "GBP");

    @Test
    void aTransactionPathGetsItsBatchAndTransferFields() {
        var context = InputContext.of(INPUT, RECEIVED, "OrgnlPmtInfAndSts[2]/TxInfAndSts[1]/ChrgsInf/Amt");
        assertThat(context)
                .containsExactly(
                        Map.entry("receivedAt", "2026-03-27T15:00:00Z"),
                        Map.entry("requestedDate", "2026-03-27"),
                        Map.entry("priority", "HIGH"),
                        Map.entry("endToEndId", "E2E-7"),
                        Map.entry("amount", "8230.00"),
                        Map.entry("currency", "GBP"));
    }

    @Test
    void aGroupPathGetsTheFileHeader() {
        assertThat(InputContext.of(INPUT, RECEIVED, "OrgnlGrpInfAndSts/GrpSts"))
                .containsExactly(
                        Map.entry("receivedAt", "2026-03-27T15:00:00Z"),
                        Map.entry("msgId", "MSG-1"),
                        Map.entry("numberOfTransactions", "3"));
    }
}

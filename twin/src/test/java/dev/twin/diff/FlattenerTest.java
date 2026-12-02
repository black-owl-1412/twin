package dev.twin.diff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FlattenerTest {

    private static final String REPORT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.002.001.10">
              <CstmrPmtStsRpt>
                <GrpHdr>
                  <MsgId>S1234</MsgId>
                  <CreDtTm>2026-03-02T10:00:00</CreDtTm>
                </GrpHdr>
                <OrgnlGrpInfAndSts>
                  <OrgnlMsgId>MSG-1</OrgnlMsgId>
                  <GrpSts>PART</GrpSts>
                </OrgnlGrpInfAndSts>
                <OrgnlPmtInfAndSts>
                  <OrgnlPmtInfId>PMT-1</OrgnlPmtInfId>
                  <TxInfAndSts>
                    <TxSts>ACCP</TxSts>
                    <ChrgsInf><Amt Ccy="USD">5.00</Amt></ChrgsInf>
                  </TxInfAndSts>
                  <TxInfAndSts>
                    <TxSts>RJCT</TxSts>
                    <StsRsnInf><Rsn><Cd>AC01</Cd></Rsn></StsRsnInf>
                  </TxInfAndSts>
                </OrgnlPmtInfAndSts>
              </CstmrPmtStsRpt>
            </Document>
            """;

    private static Map<String, String> flatten(String xml) {
        return new Flattener().flatten(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void flattensLeavesAndAttributesInDocumentOrder() {
        assertThat(flatten(REPORT))
                .containsExactly(
                        Map.entry("OrgnlGrpInfAndSts/OrgnlMsgId", "MSG-1"),
                        Map.entry("OrgnlGrpInfAndSts/GrpSts", "PART"),
                        Map.entry("OrgnlPmtInfAndSts[1]/OrgnlPmtInfId", "PMT-1"),
                        Map.entry("OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/TxSts", "ACCP"),
                        Map.entry("OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/ChrgsInf/Amt/@Ccy", "USD"),
                        Map.entry("OrgnlPmtInfAndSts[1]/TxInfAndSts[1]/ChrgsInf/Amt", "5.00"),
                        Map.entry("OrgnlPmtInfAndSts[1]/TxInfAndSts[2]/TxSts", "RJCT"),
                        Map.entry("OrgnlPmtInfAndSts[1]/TxInfAndSts[2]/StsRsnInf[1]/Rsn/Cd", "AC01"));
    }

    @Test
    void ignoredPathsNeverAppear() {
        assertThat(flatten(REPORT).keySet()).noneMatch(path -> path.startsWith("GrpHdr"));
        assertThat(new Flattener(Flattener.LIST_ELEMENTS, Set.of()).flatten(REPORT.getBytes(StandardCharsets.UTF_8)))
                .containsEntry("GrpHdr/MsgId", "S1234");
    }

    @Test
    void listElementsAreIndexedEvenWhenThereIsOnlyOne() {
        // A pain.001 with a single batch and a single transfer still gets [1] on both lists.
        var input = """
                <Document><CstmrCdtTrfInitn>
                  <PmtInf><CdtTrfTxInf><Amt><InstdAmt Ccy="EUR">10.00</InstdAmt></Amt></CdtTrfTxInf></PmtInf>
                </CstmrCdtTrfInitn></Document>
                """;
        assertThat(flatten(input))
                .containsEntry("PmtInf[1]/CdtTrfTxInf[1]/Amt/InstdAmt", "10.00")
                .containsEntry("PmtInf[1]/CdtTrfTxInf[1]/Amt/InstdAmt/@Ccy", "EUR");
    }

    @Test
    void anUnexpectedRepeatedElementIsAnErrorNotAnOverwrite() {
        assertThatThrownBy(() -> flatten("<Document><Msg><GrpHdr/><GrpHdr/></Msg></Document>"))
                .hasMessageContaining("GrpHdr repeats");
    }

    @Test
    void refusesDocumentTypeDeclarations() {
        var xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<Document><Msg><A>&x;</A></Msg></Document>";
        assertThatThrownBy(() -> flatten(xxe)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pathHelpers() {
        assertThat(Paths.withoutIndices("A[2]/B[13]/C")).isEqualTo("A/B/C");
        assertThat(Paths.pattern("A[2]/B[13]/C")).isEqualTo("A[*]/B[*]/C");
        assertThat(Paths.indexOf("OrgnlPmtInfAndSts[2]/TxInfAndSts[7]/TxSts", "TxInfAndSts"))
                .isEqualTo(7);
        assertThat(Paths.indexOf("OrgnlGrpInfAndSts/GrpSts", "TxInfAndSts")).isZero();
    }
}

package dev.twin.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.xpath;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** pain.001 in, pain.002 out, through HTTP, the real rules and a real Postgres. */
class PaymentApiIntegrationTest extends IntegrationTest {

    private static final Map<String, String> NS = Map.of("p", "urn:iso:std:iso:20022:tech:xsd:pain.002.001.10");

    @Autowired
    JdbcTemplate jdbc;

    private static byte[] fixture(String name) throws Exception {
        try (InputStream in = PaymentApiIntegrationTest.class.getResourceAsStream("/pain001/" + name)) {
            return in.readAllBytes();
        }
    }

    private ResultActions submit(byte[] file) throws Exception {
        return mockMvc.perform(
                        post("/payments").contentType(MediaType.APPLICATION_XML).content(file))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML));
    }

    /** XPath to the n-th transaction (1-based) of the n-th batch. */
    private static String tx(int batch, int transfer, String path) {
        return "/p:Document/p:CstmrPmtStsRpt/p:OrgnlPmtInfAndSts[" + batch + "]/p:TxInfAndSts[" + transfer + "]/"
                + path;
    }

    @Test
    void reportsEachTransferOfAMixedFile() throws Exception {
        submit(fixture("mixed.xml"))
                .andExpect(xpath("//p:OrgnlGrpInfAndSts/p:OrgnlMsgId", NS).string("MSG-MIXED"))
                .andExpect(xpath("//p:OrgnlGrpInfAndSts/p:OrgnlNbOfTxs", NS).string("4"))
                .andExpect(xpath("//p:OrgnlGrpInfAndSts/p:GrpSts", NS).string("PART"))
                .andExpect(xpath("count(//p:OrgnlPmtInfAndSts)", NS).number(2.0))
                // Accepted EUR transfer: free, executes on the requested day.
                .andExpect(xpath(tx(1, 1, "p:TxSts"), NS).string("ACCP"))
                .andExpect(xpath(tx(1, 1, "p:ChrgsInf/p:Amt"), NS).string("0.00"))
                .andExpect(xpath(tx(1, 1, "p:ChrgsInf/p:Amt/@Ccy"), NS).string("EUR"))
                .andExpect(xpath(tx(1, 1, "p:StsRsnInf/p:AddtlInf"), NS).string("EXEC_DATE=2026-03-03"))
                // Bad IBAN: rejected with AC01, no fee.
                .andExpect(xpath(tx(1, 2, "p:TxSts"), NS).string("RJCT"))
                .andExpect(xpath(tx(1, 2, "p:StsRsnInf/p:Rsn/p:Cd"), NS).string("AC01"))
                .andExpect(xpath(tx(1, 2, "p:ChrgsInf"), NS).doesNotExist())
                // USD 2000.00 x 0.15 % = 3.00, raised to the 5.00 minimum.
                .andExpect(xpath(tx(1, 3, "p:ChrgsInf/p:Amt"), NS).string("5.00"))
                // The second batch asks for a Saturday.
                .andExpect(xpath(tx(2, 1, "p:OrgnlEndToEndId"), NS).string("E2E-SATURDAY"))
                .andExpect(xpath(tx(2, 1, "p:StsRsnInf/p:Rsn/p:Cd"), NS).string("DT01"));
    }

    @Test
    void inReplayModeTheReceiptTimeComesFromTheHeader() throws Exception {
        // single-transfer.xml asks for 3 March. Received that day at 16:30 Paris time: past the cut-off.
        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_XML)
                        .header("X-Received-At", "2026-03-03T15:30:00Z")
                        .content(fixture("single-transfer.xml")))
                .andExpect(status().isOk())
                .andExpect(xpath(tx(1, 1, "p:StsRsnInf/p:AddtlInf"), NS).string("EXEC_DATE=2026-03-04"));
    }

    @Test
    void theSameFileTwiceIsRejectedTheSecondTime() throws Exception {
        byte[] file = fixture("single-transfer.xml");

        submit(file).andExpect(xpath("//p:GrpSts", NS).string("ACCP"));

        // Still 200: a duplicate is a rejected file, reported in the pain.002, not an HTTP error.
        submit(file)
                .andExpect(xpath("//p:GrpSts", NS).string("RJCT"))
                .andExpect(xpath("//p:OrgnlGrpInfAndSts/p:StsRsnInf/p:Rsn/p:Cd", NS)
                        .string("AM05"))
                .andExpect(xpath("//p:TxInfAndSts", NS).doesNotExist());
    }

    @Test
    void sameFileOnAFreshDatabaseGivesTheSameReportApartFromItsMsgId() throws Exception {
        byte[] file = fixture("mixed.xml");

        String first = submit(file).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        jdbc.update("DELETE FROM processed_message");
        String second = submit(file).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(first).isNotEqualTo(second); // the report MsgIds differ...
        assertThat(withoutMsgId(first)).isEqualTo(withoutMsgId(second)); // ...and nothing else does
    }

    private static String withoutMsgId(String report) {
        return report.replaceFirst("<MsgId>[^<]*</MsgId>", "<MsgId/>");
    }
}

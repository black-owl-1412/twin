package dev.twin.explain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.twin.diff.DiffGroup;
import dev.twin.diff.DiffGroup.Sample;
import dev.twin.diff.Difference.Kind;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExplainerTest {

    static final DiffGroup FEES = new DiffGroup(
            "abc123",
            "abc123",
            "OrgnlPmtInfAndSts[*]/TxInfAndSts[*]/ChrgsInf/Amt",
            Kind.CHANGED,
            "<number> → <number> (higher)",
            42,
            30,
            List.of(new Sample(
                    "0007.xml",
                    "OrgnlPmtInfAndSts[1]/TxInfAndSts[2]/ChrgsInf/Amt",
                    "15.00",
                    "20.00",
                    Map.of("amount", "10000.00", "currency", "USD"))));

    private static Explainer.Explanation explain(StubLlm stub) throws InterruptedException {
        return new Explainer(stub.client(Duration.ofSeconds(5))).explain(List.of(FEES), "diff --git ...", "Raise fees");
    }

    @Test
    void aValidReplyIsUsedAsItIs() throws Exception {
        try (var stub = new StubLlm()
                .reply("{\"label\":\"intended_change\",\"reason\":\"The ticket raises fees.\",\"confidence\":0.8}")) {
            var e = explain(stub);
            assertThat(e.label()).isEqualTo(Explainer.INTENDED);
            assertThat(e.reason()).isEqualTo("The ticket raises fees.");
            assertThat(e.confidence()).isEqualTo(0.8);
            assertThat(e.attempts()).isEqualTo(1);
        }
    }

    @Test
    void anInvalidReplyIsRetriedWithTheValidationError() throws Exception {
        try (var stub = new StubLlm()
                .reply("{\"label\":\"maybe\",\"reason\":\"not sure\"}")
                .reply("{\"label\":\"probable_regression\",\"reason\":\"Not in the ticket.\",\"confidence\":0.6}")) {
            var e = explain(stub);
            assertThat(e.label()).isEqualTo(Explainer.REGRESSION);
            assertThat(e.attempts()).isEqualTo(2);
            assertThat(stub.requests.get(1))
                    .contains("previous reply was invalid")
                    .contains("got \\\"maybe\\\"");
        }
    }

    @Test
    void twoFailuresMakeTheGroupUnexplained() throws Exception {
        try (var stub = new StubLlm().reply("I think this is fine").error(500, "token repeat limit reached")) {
            var e = explain(stub);
            assertThat(e.label()).isEqualTo(Explainer.UNEXPLAINED);
            assertThat(e.attempts()).isEqualTo(2);
            assertThat(e.error()).contains("HTTP 500");
        }
    }

    @Test
    void aServerErrorThenAValidReplySucceeds() throws Exception {
        try (var stub = new StubLlm()
                .error(500, "busy")
                .reply("{\"label\":\"intended_change\",\"reason\":\"Matches the ticket.\"}")) {
            assertThat(explain(stub).label()).isEqualTo(Explainer.INTENDED);
        }
    }

    @Test
    void confidenceIsClampedAndDefaultsToUnsure() throws Exception {
        var explainer = new Explainer(null);
        assertThat(explainer
                        .parse("{\"label\":\"intended_change\",\"reason\":\"r\",\"confidence\":7}")
                        .confidence())
                .isEqualTo(1.0);
        assertThat(explainer
                        .parse("{\"label\":\"intended_change\",\"reason\":\"r\",\"confidence\":-1}")
                        .confidence())
                .isEqualTo(0.0);
        assertThat(explainer
                        .parse("{\"label\":\"intended_change\",\"reason\":\"r\"}")
                        .confidence())
                .isEqualTo(0.5);
    }
}

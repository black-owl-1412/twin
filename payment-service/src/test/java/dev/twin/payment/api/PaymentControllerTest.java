package dev.twin.payment.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.twin.payment.ClockConfig;
import dev.twin.payment.domain.PaymentProcessor;
import dev.twin.payment.xml.Pain001Parser;
import dev.twin.payment.xml.Pain002Writer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PaymentController.class)
@Import({Pain001Parser.class, ClockConfig.class})
class PaymentControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PaymentProcessor processor;

    @MockitoBean
    Pain002Writer writer;

    @Test
    void malformedXmlIsABadRequest() throws Exception {
        mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_XML).content("<Document><oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void receiptTimeHeaderIsRefusedOutsideReplayMode() throws Exception {
        mockMvc.perform(post("/payments")
                        .contentType(MediaType.APPLICATION_XML)
                        .header("X-Received-At", "2026-03-02T15:30:00Z")
                        .content("<Document/>"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("X-Received-At is only accepted in replay mode"));
    }
}

package dev.twin.payment;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class DuplicateFileIntegrationTest extends IntegrationTest {

    private byte[] fixture(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/pain001/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void theSameFileTwiceIsRejectedTheSecondTime() throws Exception {
        byte[] file = fixture("single-transfer.xml");

        mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_XML).content(file))
                .andExpect(status().isOk())
                .andExpect(content().string("ACCP"));

        // Still 200: a duplicate is a rejected file, reported in the response, not an HTTP error.
        mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_XML).content(file))
                .andExpect(status().isOk())
                .andExpect(content().string("RJCT AM05"));
    }
}

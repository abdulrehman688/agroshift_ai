package com.agroshift.backend.lens;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatControllerTest {
    @Test
    void androidChatUsesFieldContextAndIndependentLimits() throws Exception {
        ObjectMapper json = new ObjectMapper();
        GeminiLensAdvisor.Transport fake = (url, key, body) -> {
            assertEquals("test", key);
            assertTrue(body.contains("wheat"));
            assertTrue(body.contains("Urdu"));
            String reply = """
                    {"reply":"Check the soil","actions":["Use 2 kg per acre","Inspect leaves"],
                     "needs_expert":[],"fieldDataUsed":true}
                    """;
            var result = json.createObjectNode();
            result.putArray("candidates").addObject().putObject("content")
                    .putArray("parts").addObject().put("text", reply);
            return result.toString();
        };
        var controller = new ChatController(json, fake, "test", "model", new LensGuards(Clock.systemUTC(), 1, 5),
                new ServerQuota(""), 5);
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String request = """
                {"lang":"ur","messages":[{"role":"user","content":"What should I check?"}],
                 "analysis":{"current_crops":["wheat"]}}
                """;
        String first = UUID.randomUUID().toString();
        mvc.perform(post("/v1/chat").header("X-Install-Id", first).contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("Check the soil"))
                .andExpect(jsonPath("$.points[0].type").value("observed"))
                .andExpect(jsonPath("$.actions[0]").value("Inspect leaves"));
        mvc.perform(post("/v1/chat").header("X-Install-Id", first).contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isTooManyRequests());
        mvc.perform(post("/v1/chat").header("X-Install-Id", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());
    }
}

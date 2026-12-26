package com.agroshift.backend.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class GeminiLensAdvisorTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final LensRequest REQUEST = new LensRequest("Why yellow?", "ur", "wheat", "tillering",
            List.of(new Evidence("E1", "Rain", "3", "mm", "2026-11-22", "Open-Meteo")), true);

    private static String reply(String text) throws java.io.IOException {
        return JSON.writeValueAsString(JSON.createObjectNode().set("candidates", JSON.createArrayNode().add(
                JSON.createObjectNode().put("finishReason", "STOP").set("content", JSON.createObjectNode()
                        .set("parts", JSON.createArrayNode().add(JSON.createObjectNode().put("text", text)))))));
    }

    @Test
    void sendsPhotoQuestionSchemaAndKeyHeaderOnly() throws Exception {
        AtomicReference<String> url = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> key = new AtomicReference<>();
        String draft = "{\"photoUsable\":true,\"retakeTip\":\"\",\"photoShows\":\"Yellow tips\",\"fieldNotes\":[],"
                + "\"possibleCauses\":[{\"name\":\"Rust\",\"reason\":\"Spots\"}],\"canSuggestCauses\":true,"
                + "\"checkNext\":[\"Look under leaves\"],\"expertWhen\":\"If it spreads\",\"emergency\":false,\"outOfScope\":false}";
        GeminiLensAdvisor advisor = new GeminiLensAdvisor((u, k, b) -> {
            url.set(u);
            key.set(k);
            body.set(b);
            return reply(draft);
        }, "secret", "gemini-flash-latest", false);
        LensDraft result = advisor.draft(new byte[] {1, 2, 3}, REQUEST);
        assertEquals("Rust", result.possibleCauses().get(0).name());
        assertTrue(url.get().endsWith("/models/gemini-flash-latest:generateContent"));
        assertFalse(url.get().contains("secret"));
        assertEquals("secret", key.get());
        JsonNode sent = JSON.readTree(body.get());
        JsonNode parts = sent.at("/contents/0/parts");
        assertEquals("image/jpeg", parts.get(0).at("/inline_data/mime_type").asText());
        assertEquals("AQID", parts.get(0).at("/inline_data/data").asText());
        assertTrue(parts.get(1).get("text").asText().contains("Urdu"));
        assertEquals("application/json", sent.at("/generationConfig/responseMimeType").asText());
        assertTrue(sent.at("/generationConfig/responseSchema/properties").has("possibleCauses"));
        assertTrue(sent.at("/systemInstruction/parts/0/text").asText().contains("Never give a fertilizer"));
        assertTrue(advisor.trainsOnInputs());
        assertFalse(new GeminiLensAdvisor((u, k, b) -> "", "k", "m", true).trainsOnInputs());
    }

    @Test
    void blockedAnswerBecomesAskAnExpert() throws Exception {
        String blocked = "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}";
        LensDraft result = new GeminiLensAdvisor((u, k, b) -> blocked, "k", "m", false).draft(new byte[] {1}, REQUEST);
        assertFalse(result.canSuggestCauses());
        assertTrue(result.expertWhen().length() > 0);
    }

    @Test
    void brokenRepliesAndTransportErrorsAreReported() {
        assertThrows(LensAdvisor.LensUnavailableException.class, () ->
                new GeminiLensAdvisor((u, k, b) -> "{\"candidates\":[]}", "k", "m", false).draft(new byte[] {1}, REQUEST));
        assertThrows(LensAdvisor.LensUnavailableException.class, () ->
                new GeminiLensAdvisor((u, k, b) -> reply("not json"), "k", "m", false).draft(new byte[] {1}, REQUEST));
        assertThrows(LensAdvisor.LensUnavailableException.class, () ->
                new GeminiLensAdvisor((u, k, b) -> {
                    throw new java.io.IOException("offline");
                }, "k", "m", false).draft(new byte[] {1}, REQUEST));
    }
}

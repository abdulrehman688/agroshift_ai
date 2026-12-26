package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

/**
 * Field Lens on the Gemini API through its REST endpoint. The key is sent in a header, never in the URL. On Google's
 * unpaid tier submitted content may be used to improve Google's products, so this advisor reports that and the
 * server asks for each farmer's consent.
 */
public final class GeminiLensAdvisor implements LensAdvisor {
    static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Sends one JSON request and returns the JSON reply. Replaced in tests. */
    @FunctionalInterface
    interface Transport {
        String post(String url, String apiKey, String body) throws IOException, InterruptedException;
    }

    private final Transport transport;
    private final String apiKey;
    private final String model;
    private final boolean paid;

    public GeminiLensAdvisor(String apiKey, String model, boolean paid) {
        this(httpTransport(), apiKey, model, paid);
    }

    GeminiLensAdvisor(Transport transport, String apiKey, String model, boolean paid) {
        this.transport = transport;
        this.apiKey = apiKey;
        this.model = model;
        this.paid = paid;
    }

    @Override
    public boolean trainsOnInputs() {
        return !paid;
    }

    @Override
    public String provider() {
        return "gemini";
    }

    @Override
    public LensDraft draft(byte[] jpeg, LensRequest request) throws LensUnavailableException {
        String reply;
        try {
            reply = transport.post(BASE + model + ":generateContent", apiKey, requestBody(jpeg, request));
        } catch (IOException failed) {
            throw new LensUnavailableException("Gemini request failed", failed);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new LensUnavailableException("Gemini request interrupted", stopped);
        }
        try {
            JsonNode root = JSON.readTree(reply);
            if (root.at("/promptFeedback/blockReason").isTextual()) {
                return refusedDraft();
            }
            JsonNode candidate = root.path("candidates").path(0);
            String finish = candidate.path("finishReason").asText("");
            if ("SAFETY".equals(finish) || "PROHIBITED_CONTENT".equals(finish) || "BLOCKLIST".equals(finish)) {
                return refusedDraft();
            }
            JsonNode text = candidate.at("/content/parts/0/text");
            if (!text.isTextual()) {
                throw new LensUnavailableException("Gemini returned no answer", null);
            }
            return JSON.readValue(text.asText(), LensDraft.class);
        } catch (JsonProcessingException broken) {
            throw new LensUnavailableException("Gemini answer was not valid JSON", broken);
        }
    }

    private static LensDraft refusedDraft() {
        return new LensDraft(true, "", "", List.of(), List.of(), false, List.of(),
                "Show this plant to your local agriculture officer.", false, false);
    }

    private static String requestBody(byte[] jpeg, LensRequest request) {
        ObjectNode body = JSON.createObjectNode();
        body.putObject("systemInstruction").putArray("parts").addObject().put("text", LensPrompt.SYSTEM);
        ArrayNode parts = body.putArray("contents").addObject().put("role", "user").putArray("parts");
        ObjectNode image = parts.addObject().putObject("inline_data");
        image.put("mime_type", "image/jpeg");
        image.put("data", Base64.getEncoder().encodeToString(jpeg));
        parts.addObject().put("text", LensPrompt.message(request));
        ObjectNode config = body.putObject("generationConfig");
        config.put("responseMimeType", "application/json");
        config.set("responseSchema", schema());
        return body.toString();
    }

    private static ObjectNode schema() {
        ObjectNode note = object();
        props(note).set("text", type("STRING"));
        props(note).set("evidenceIds", array(type("STRING")));
        required(note, "text", "evidenceIds");
        ObjectNode cause = object();
        props(cause).set("name", type("STRING"));
        props(cause).set("reason", type("STRING"));
        required(cause, "name", "reason");
        ObjectNode draft = object();
        ObjectNode p = props(draft);
        p.set("photoUsable", type("BOOLEAN"));
        p.set("retakeTip", type("STRING"));
        p.set("photoShows", type("STRING"));
        p.set("fieldNotes", array(note));
        p.set("possibleCauses", array(cause));
        p.set("canSuggestCauses", type("BOOLEAN"));
        p.set("checkNext", array(type("STRING")));
        p.set("expertWhen", type("STRING"));
        p.set("emergency", type("BOOLEAN"));
        p.set("outOfScope", type("BOOLEAN"));
        required(draft, "photoUsable", "retakeTip", "photoShows", "fieldNotes", "possibleCauses", "canSuggestCauses",
                "checkNext", "expertWhen", "emergency", "outOfScope");
        return draft;
    }

    private static ObjectNode type(String type) {
        return JSON.createObjectNode().put("type", type);
    }

    private static ObjectNode object() {
        ObjectNode node = type("OBJECT");
        node.putObject("properties");
        return node;
    }

    private static ObjectNode props(ObjectNode node) {
        return (ObjectNode) node.get("properties");
    }

    private static ObjectNode array(ObjectNode items) {
        ObjectNode node = type("ARRAY");
        node.set("items", items);
        return node;
    }

    private static void required(ObjectNode node, String... names) {
        ArrayNode list = node.putArray("required");
        for (String name : names) {
            list.add(name);
        }
    }

    static Transport httpTransport() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        return (url, key, body) -> {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(80))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", key)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("Gemini HTTP " + response.statusCode());
            }
            return response.body();
        };
    }
}

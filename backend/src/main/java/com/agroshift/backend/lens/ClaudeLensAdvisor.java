package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.TextBlockParam;
import java.util.Base64;
import java.util.List;

/**
 * Field Lens on Claude. The API key comes only from this server's ANTHROPIC_API_KEY environment variable.
 * Server-side refusal fallbacks are turned on, and a refusal becomes a safe "ask an expert" answer.
 */
public final class ClaudeLensAdvisor implements LensAdvisor {
    static final String MODEL = "claude-opus-5-5";
    private static final long MAX_TOKENS = 16000L;
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;

    public ClaudeLensAdvisor() {
        this(AnthropicOkHttpClient.fromEnv());
    }

    ClaudeLensAdvisor(AnthropicClient client) {
        this.client = client;
    }

    @Override
    public String provider() {
        return "claude";
    }

    @Override
    public LensDraft draft(byte[] jpeg, LensRequest request) throws LensUnavailableException {
        ImageBlockParam image = ImageBlockParam.builder()
                .source(Base64ImageSource.builder()
                        .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                        .data(Base64.getEncoder().encodeToString(jpeg))
                        .build())
                .build();
        StructuredMessageCreateParams<LensDraft> params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(MAX_TOKENS)
                .system(LensPrompt.SYSTEM)
                .outputConfig(LensDraft.class)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .addUserMessageOfContentBlockParams(List.of(
                        ContentBlockParam.ofImage(image),
                        ContentBlockParam.ofText(TextBlockParam.builder().text(LensPrompt.message(request)).build())))
                .putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
                .build();
        try {
            StructuredMessage<LensDraft> response = client.messages().create(params);
            if (response.stopReason().map(StopReason.REFUSAL::equals).orElse(false)) {
                return refusedDraft();
            }
            return response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(text -> text.text())
                    .findFirst()
                    .orElseThrow(() -> new LensUnavailableException("Empty Field Lens answer", null));
        } catch (AnthropicException failed) {
            throw new LensUnavailableException("Field Lens model request failed", failed);
        }
    }

    private static LensDraft refusedDraft() {
        return new LensDraft(true, "", "", List.of(), List.of(), false, List.of(),
                "Show this plant to your local agriculture officer.", false, false);
    }
}

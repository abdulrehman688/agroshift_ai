package com.agroshift.backend.lens;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Picks the Field Lens AI from environment settings. LENS_PROVIDER chooses "gemini" (default) or "claude". A
 * provider is only created when its key is set, so the app gets a clear "not connected" reply otherwise.
 */
@Configuration
public class LensConfig {
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    LensGuards lensGuards(Clock clock, @Value("${agroshift.lens.per-install-per-hour}") int perInstall,
            @Value("${agroshift.lens.global-per-hour}") int global) {
        return new LensGuards(clock, perInstall, global);
    }

    @Bean
    @ConditionalOnExpression("!'${GEMINI_API_KEY:}'.isBlank() and '${LENS_PROVIDER:gemini}' != 'claude'")
    LensAdvisor geminiLensAdvisor(@Value("${GEMINI_API_KEY}") String key,
            @Value("${GEMINI_MODEL:gemini-flash-latest}") String model,
            @Value("${GEMINI_PAID_TIER:false}") boolean paid) {
        return new GeminiLensAdvisor(key, model, paid);
    }

    @Bean
    @ConditionalOnExpression("!'${ANTHROPIC_API_KEY:}'.isBlank() and ('${LENS_PROVIDER:gemini}' == 'claude'"
            + " or '${GEMINI_API_KEY:}'.isBlank())")
    LensAdvisor claudeLensAdvisor() {
        return new ClaudeLensAdvisor();
    }
}

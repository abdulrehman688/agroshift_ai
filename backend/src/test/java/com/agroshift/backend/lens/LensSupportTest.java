package com.agroshift.backend.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.LensAnswer;
import com.agroshift.backend.lens.LensModels.LensRequest;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;

class LensSupportTest {
    private static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-11-24T06:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static byte[] png(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void sanitizerReturnsResizedJpegWithoutMetadata() throws Exception {
        byte[] clean = PhotoSanitizer.clean(png(4000, 3000));
        assertEquals((byte) 0xFF, clean[0]);
        assertEquals((byte) 0xD8, clean[1]);
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(clean));
        assertEquals(PhotoSanitizer.MAX_EDGE, read.getWidth());
        for (int i = 0; i + 1 < clean.length; i++) {
            assertFalse((clean[i] & 0xFF) == 0xFF && (clean[i + 1] & 0xFF) == 0xE1, "EXIF block found");
        }
    }

    @Test
    void sanitizerRejectsTinyAndBrokenFiles() throws Exception {
        assertEquals(PhotoSanitizer.RejectedPhoto.Reason.TOO_SMALL,
                assertThrows(PhotoSanitizer.RejectedPhoto.class, () -> PhotoSanitizer.clean(png(100, 100))).reason());
        assertEquals(PhotoSanitizer.RejectedPhoto.Reason.NOT_AN_IMAGE,
                assertThrows(PhotoSanitizer.RejectedPhoto.class, () -> PhotoSanitizer.clean(new byte[] {1, 2, 3})).reason());
    }

    @Test
    void guardsLimitPerInstallAndRecoverAfterAnHour() {
        MovingClock clock = new MovingClock();
        LensGuards guards = new LensGuards(clock, 2, 3);
        assertTrue(guards.tryAcquire("a"));
        assertTrue(guards.tryAcquire("a"));
        assertFalse(guards.tryAcquire("a"));
        assertTrue(guards.tryAcquire("b"));
        assertFalse(guards.tryAcquire("c"));
        clock.now = clock.now.plus(Duration.ofMinutes(61));
        assertTrue(guards.tryAcquire("a"));
    }

    @Test
    void rememberedAnswersExpire() {
        MovingClock clock = new MovingClock();
        LensGuards guards = new LensGuards(clock, 5, 5);
        LensAnswer answer = new LensAnswer(true, "", "x", List.of(), List.of(), false, List.of(), "", false, false, 0);
        guards.remember("k", answer);
        assertNotNull(guards.remembered("k"));
        clock.now = clock.now.plus(Duration.ofHours(2));
        assertNull(guards.remembered("k"));
    }

    @Test
    void promptListsEvidenceAndLanguage() {
        String text = LensPrompt.message(new LensRequest("Kya masla hai", "ur-PK", "cotton", "flowering",
                List.of(new Evidence("E1", "Rain", "3", "mm", "2026-11-22", "Open-Meteo"))));
        assertTrue(text.contains("Urdu"));
        assertTrue(text.contains("[E1] Rain: 3 mm (2026-11-22, Open-Meteo)"));
        assertTrue(LensPrompt.SYSTEM.contains("Never give a fertilizer or pesticide"));
    }

    @Test
    void noKeyMeansNoModelAdvisor() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
                .withUserConfiguration(LensConfig.class)
                .withPropertyValues("ANTHROPIC_API_KEY=", "GEMINI_API_KEY=", "agroshift.lens.per-install-per-hour=1",
                        "agroshift.lens.global-per-hour=1")
                .run(context -> assertFalse(context.containsBean("claudeLensAdvisor")));
    }

    @Test
    void geminiIsChosenByDefaultAndClaudeOnRequest() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(LensConfig.class)
                .withPropertyValues("agroshift.lens.per-install-per-hour=1", "agroshift.lens.global-per-hour=1");
        runner.withPropertyValues("GEMINI_API_KEY=g", "ANTHROPIC_API_KEY=a").run(context -> {
            assertTrue(context.containsBean("geminiLensAdvisor"));
            assertFalse(context.containsBean("claudeLensAdvisor"));
        });
        runner.withPropertyValues("GEMINI_API_KEY=g", "ANTHROPIC_API_KEY=a", "LENS_PROVIDER=claude").run(context -> {
            assertFalse(context.containsBean("geminiLensAdvisor"));
            assertTrue(context.containsBean("claudeLensAdvisor"));
        });
        runner.withPropertyValues("GEMINI_API_KEY=", "ANTHROPIC_API_KEY=a").run(context ->
                assertTrue(context.containsBean("claudeLensAdvisor")));
    }
}

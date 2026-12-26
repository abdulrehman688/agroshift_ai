package com.agroshift.backend.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.agroshift.backend.lens.LensModels.Cause;
import com.agroshift.backend.lens.LensModels.LensDraft;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"agroshift.lens.per-install-per-hour=2", "ANTHROPIC_API_KEY=", "GEMINI_API_KEY="})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class LensControllerTest {
    static final AtomicInteger CALLS = new AtomicInteger();

    @TestConfiguration
    static class FakeAdvisor {
        @Bean
        LensAdvisor fakeAdvisor() {
            return new LensAdvisor() {
                @Override
                public boolean trainsOnInputs() {
                    return true;
                }

                @Override
                public LensDraft draft(byte[] jpeg, LensModels.LensRequest request) {
                CALLS.incrementAndGet();
                return new LensDraft(true, "", "Yellow streaks on leaves", List.of(),
                        List.of(new Cause("Yellow rust", "Streaks of yellow powder"),
                                new Cause("Nitrogen shortage", "Apply 2 kg per acre")),
                        true, List.of("Rub a leaf and look for yellow powder"), "If many plants show it", false, false);
                }
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void reset() {
        CALLS.set(0);
    }

    private static MockMultipartFile photo() throws Exception {
        BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new MockMultipartFile("photo", "leaf.png", "image/png", out.toByteArray());
    }

    private static MockMultipartFile request() {
        String json = "{\"question\":\"What is wrong?\",\"language\":\"en\",\"crop\":\"wheat\",\"stage\":\"heading\","
                + "\"trainingConsent\":true,"
                + "\"evidence\":[{\"id\":\"E1\",\"label\":\"Rain\",\"value\":\"12\",\"unit\":\"mm\",\"date\":\"2026-11-20\",\"source\":\"Open-Meteo\"}]}";
        return new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void answersAndRemovesDoseAdvice() throws Exception {
        mvc.perform(multipart("/v1/lens").file(photo()).file(request())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .header("X-Install-Id", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.possibleCauses.length()").value(1))
                .andExpect(jsonPath("$.possibleCauses[0].name").value("Yellow rust"))
                .andExpect(jsonPath("$.removedClaims").value(1));
    }

    @Test
    void sameIdempotencyKeyIsAnsweredOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String install = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/v1/lens").file(photo()).file(request())
                    .header("Idempotency-Key", key).header("X-Install-Id", install)).andExpect(status().isOk());
        }
        assertEquals(1, CALLS.get());
    }

    @Test
    void limitsPhotosPerInstall() throws Exception {
        String install = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/v1/lens").file(photo()).file(request())
                    .header("Idempotency-Key", UUID.randomUUID().toString()).header("X-Install-Id", install))
                    .andExpect(status().isOk());
        }
        mvc.perform(multipart("/v1/lens").file(photo()).file(request())
                        .header("Idempotency-Key", UUID.randomUUID().toString()).header("X-Install-Id", install))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void rejectsFilesThatAreNotPhotos() throws Exception {
        MockMultipartFile text = new MockMultipartFile("photo", "a.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/v1/lens").file(text).file(request())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .header("X-Install-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnsupportedMediaType());
        assertTrue(CALLS.get() == 0);
    }

    @Test
    void rejectsMissingOrBadIds() throws Exception {
        mvc.perform(multipart("/v1/lens").file(photo()).file(request())
                        .header("Idempotency-Key", "not-a-uuid").header("X-Install-Id", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void healthShowsFieldLensReadyAndTrainingNotice() throws Exception {
        mvc.perform(get("/v1/health")).andExpect(status().isOk()).andExpect(jsonPath("$.fieldLens").value(true))
                .andExpect(jsonPath("$.photosMayTrainModels").value(true));
    }

    @Test
    void refusesWithoutConsentWhenProviderMayTrain() throws Exception {
        String json = "{\"question\":\"What is wrong?\",\"language\":\"en\",\"evidence\":[]}";
        MockMultipartFile noConsent = new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/v1/lens").file(photo()).file(noConsent)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .header("X-Install-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());
        assertEquals(0, CALLS.get());
    }
}

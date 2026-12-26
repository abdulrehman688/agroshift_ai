package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.LensAnswer;
import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Field Lens API. Photos are cleaned, answered once per idempotency key and never stored. */
@RestController
public class LensController {
    private static final Logger LOG = LoggerFactory.getLogger(LensController.class);
    private static final int MAX_QUESTION = 600;
    private static final int MAX_EVIDENCE = 30;
    private static final int MAX_FIELD = 200;
    private static final Pattern EVIDENCE_ID = Pattern.compile("E\\d{1,2}");

    private final Optional<LensAdvisor> advisor;
    private final LensGuards guards;
    private final ServerQuota quota;
    private final int globalLimit;

    public LensController(Optional<LensAdvisor> advisor, LensGuards guards, ServerQuota quota,
            @org.springframework.beans.factory.annotation.Value("${agroshift.lens.global-per-hour}") int globalLimit) {
        this.quota = quota;
        this.globalLimit = globalLimit;
        this.advisor = advisor;
        this.guards = guards;
    }

    @GetMapping("/v1/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "fieldLens", advisor.isPresent(),
                "provider", advisor.map(LensAdvisor::provider).orElse("none"),
                "photosMayTrainModels", advisor.map(LensAdvisor::trainsOnInputs).orElse(false));
    }

    @PostMapping(value = "/v1/lens", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public LensAnswer lens(@RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Install-Id") String installId,
            @RequestPart("photo") MultipartFile photo,
            @RequestPart("request") LensRequest request) {
        String key = uuid(idempotencyKey, "Idempotency-Key");
        String install = uuid(installId, "X-Install-Id");
        validate(request);
        LensAnswer earlier = guards.remembered(install + ":" + key);
        if (earlier != null) {
            return earlier;
        }
        LensAdvisor ready = advisor.orElseThrow(() ->
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Field Lens is not configured on this server"));
        if (ready.trainsOnInputs() && !request.trainingConsent()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer consent is required for this AI provider");
        }
        byte[] jpeg = cleanPhoto(photo);
        if (!guards.tryAcquire(install)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many photos this hour");
        }
        quota.acquire("lens", globalLimit);
        LensDraft draft;
        try {
            draft = ready.draft(jpeg, request);
        } catch (LensAdvisor.LensUnavailableException failed) {
            LOG.warn("Field Lens model call failed: {}", failed.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Field Lens could not answer right now");
        }
        LensAnswer answer = AnswerVerifier.verify(draft, request);
        guards.remember(install + ":" + key, answer);
        return answer;
    }

    private static byte[] cleanPhoto(MultipartFile photo) {
        try {
            return PhotoSanitizer.clean(photo.getBytes());
        } catch (IOException unreadable) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo could not be read");
        } catch (PhotoSanitizer.RejectedPhoto rejected) {
            throw switch (rejected.reason()) {
                case TOO_LARGE -> new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Photo is too large");
                case TOO_SMALL -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Photo is too small");
                case NOT_AN_IMAGE -> new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Not a photo");
            };
        }
    }

    private static String uuid(String value, String name) {
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException | NullPointerException bad) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + " must be a UUID");
        }
    }

    private static void validate(LensRequest request) {
        if (request == null || request.question() == null || request.question().length() > MAX_QUESTION
                || request.evidence().size() > MAX_EVIDENCE || tooLong(request.crop()) || tooLong(request.stage())
                || tooLong(request.language())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Field Lens request");
        }
        for (Evidence item : request.evidence()) {
            if (item == null || item.id() == null || !EVIDENCE_ID.matcher(item.id()).matches() || tooLong(item.label())
                    || tooLong(item.value()) || tooLong(item.unit()) || tooLong(item.date()) || tooLong(item.source())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid field evidence");
            }
        }
    }

    private static boolean tooLong(String value) {
        return value != null && value.length() > MAX_FIELD;
    }
}

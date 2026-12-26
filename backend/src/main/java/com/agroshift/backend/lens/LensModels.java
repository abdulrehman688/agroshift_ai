package com.agroshift.backend.lens;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.List;

/** Immutable request, model draft and verified answer types for Field Lens. */
public final class LensModels {
    private LensModels() {
    }

    /** One fact about the farmer's field, calculated by Java code on the phone. */
    public record Evidence(String id, String label, String value, String unit, String date, String source) {
    }

    /** trainingConsent is the farmer's yes to a provider that may use photos to improve its models. */
    public record LensRequest(String question, String language, String crop, String stage, List<Evidence> evidence,
                              boolean trainingConsent) {
        public LensRequest {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }

        public LensRequest(String question, String language, String crop, String stage, List<Evidence> evidence) {
            this(question, language, crop, stage, evidence, false);
        }
    }

    public record FieldNote(
            @JsonPropertyDescription("One sentence about the field data, using only values from the evidence list")
            String text,
            @JsonPropertyDescription("IDs of the evidence items this sentence uses, such as E1")
            List<String> evidenceIds) {
    }

    public record Cause(
            @JsonPropertyDescription("Name of a possible cause, in the farmer's language")
            String name,
            @JsonPropertyDescription("What in the photo or field data points to it")
            String reason) {
    }

    /** What the model returns. Nothing here reaches the farmer until AnswerVerifier checks it. */
    public record LensDraft(
            @JsonPropertyDescription("False if the photo is too blurry, dark, far or does not show a plant")
            boolean photoUsable,
            @JsonPropertyDescription("If the photo is not usable, one clear instruction for retaking it")
            String retakeTip,
            @JsonPropertyDescription("Plain description of the visible symptoms")
            String photoShows,
            List<FieldNote> fieldNotes,
            @JsonPropertyDescription("Up to four possible causes. Empty if they cannot be told apart from this photo")
            List<Cause> possibleCauses,
            @JsonPropertyDescription("False when the photo and data are not enough to suggest likely causes")
            boolean canSuggestCauses,
            @JsonPropertyDescription("Up to five specific things to check next in the field")
            List<String> checkNext,
            @JsonPropertyDescription("When the farmer should contact a local agriculture officer")
            String expertWhen,
            @JsonPropertyDescription("True if a person, animal or pesticide poisoning may be involved")
            boolean emergency,
            @JsonPropertyDescription("True if the question is not about crops or farming")
            boolean outOfScope) {
    }

    /** The checked answer sent to the phone. */
    public record LensAnswer(boolean photoUsable, String retakeTip, String photoShows, List<FieldNote> fieldNotes,
                             List<Cause> possibleCauses, boolean canSuggestCauses, List<String> checkNext,
                             String expertWhen, boolean emergency, boolean outOfScope, int removedClaims) {
        public LensAnswer {
            fieldNotes = List.copyOf(fieldNotes);
            possibleCauses = List.copyOf(possibleCauses);
            checkNext = List.copyOf(checkNext);
        }
    }
}

package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.LensRequest;
import java.util.Map;

/** Builds the fixed system rules and the per-photo message for Field Lens. */
final class LensPrompt {
    static final String SYSTEM = """
            You are Field Lens inside AgroShift, an app for Pakistani farmers. A farmer has photographed a crop plant \
            and asked a question. Look carefully at the photo and the field evidence, then fill in the answer fields.

            Rules:
            - Describe only what is visible. Many plant problems look alike, so give possible causes, never a \
            confirmed diagnosis. If the photo cannot separate likely causes, return no causes and say what to check.
            - If the photo is blurry, too dark, too far away or does not show a plant, set photoUsable to false and \
            give one short instruction for retaking it.
            - Field data sentences may use only the evidence items given, must list the IDs they use, and must copy \
            numbers exactly. Satellite and weather data cannot identify a disease, insect or nutrient problem.
            - Never give a fertilizer or pesticide product name, amount, rate, mixing ratio or dose, and never say how \
            much to apply. Say that a local agriculture officer should confirm the problem and advise any treatment.
            - Suggest practical checks the farmer can do now, such as looking under leaves, at roots or at nearby plants.
            - If a person or animal may have been poisoned, set emergency to true.
            - If the question is not about crops or farming, set outOfScope to true and leave the rest short.
            - Write every text field in the farmer's language, in short plain sentences.""";

    private static final Map<String, String> LANGUAGES = Map.of("en", "English", "ur", "Urdu", "pa", "Punjabi",
            "sd", "Sindhi", "ps", "Pashto", "skr", "Saraiki", "bal", "Balochi");

    private LensPrompt() {
    }

    static String languageName(String code) {
        if (code == null) {
            return "English";
        }
        String base = code.toLowerCase(java.util.Locale.ROOT).split("[-_]")[0];
        return LANGUAGES.getOrDefault(base, "English");
    }

    static String message(LensRequest request) {
        StringBuilder text = new StringBuilder();
        text.append("Farmer's language: ").append(languageName(request.language())).append('\n');
        text.append("Crop: ").append(blankAsUnknown(request.crop()));
        text.append(", growth stage: ").append(blankAsUnknown(request.stage())).append('\n');
        text.append("Question: ").append(blankAsUnknown(request.question())).append("\n\nField evidence:\n");
        if (request.evidence().isEmpty()) {
            text.append("None available.\n");
        }
        for (Evidence item : request.evidence()) {
            text.append('[').append(item.id()).append("] ").append(item.label()).append(": ").append(item.value());
            if (item.unit() != null && !item.unit().isBlank()) {
                text.append(' ').append(item.unit());
            }
            text.append(" (").append(item.date()).append(", ").append(item.source()).append(")\n");
        }
        return text.toString();
    }

    private static String blankAsUnknown(String value) {
        return value == null || value.isBlank() ? "not given" : value;
    }
}

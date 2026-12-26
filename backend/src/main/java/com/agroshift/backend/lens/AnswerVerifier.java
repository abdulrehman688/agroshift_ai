package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.Cause;
import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.FieldNote;
import com.agroshift.backend.lens.LensModels.LensAnswer;
import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks every model answer before it reaches a farmer. Field facts must cite known evidence and use only its
 * numbers, and anything that looks like a fertilizer or pesticide dose is removed.
 */
public final class AnswerVerifier {
    private static final int MAX_CAUSES = 4;
    private static final int MAX_CHECKS = 5;
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern DOSE = Pattern.compile(
            "(\\d+(?:\\.\\d+)?\\s*(ml|millilit\\w*|l|lit\\w*|g|gm|gram\\w*|kg|kilo\\w*|mg|oz|ounce\\w*|tola\\w*|bag\\w*|bori\\w*|packet\\w*|ppm|%)(?!\\p{L}))"
                    + "|\\bper\\s+(acre|kanal|marla|hectare|litre|liter|tank|pump)\\b"
                    + "|\\bdos(e|es|age)\\b|\\bmix\\b.*\\bwater\\b"
                    + "|ملی\\s*لیٹر|لیٹر|گرام|کلو|بوری|بوریاں|فی\\s*ایکڑ|فی\\s*کنال|مقدار|خوراک",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern EMERGENCY = Pattern.compile(
            "poison|swallow|drank|drink\\w*\\s+(pesticide|spray)|vomit|unconscious|faint|zehr|زہر|بے\\s*ہوش|الٹی|نگل",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private AnswerVerifier() {
    }

    public static boolean isEmergency(String text) {
        return text != null && EMERGENCY.matcher(text).find();
    }

    public static LensAnswer verify(LensDraft draft, LensRequest request) {
        boolean emergency = draft.emergency() || isEmergency(request.question());
        if (!draft.photoUsable()) {
            return new LensAnswer(false, clean(draft.retakeTip()), "", List.of(), List.of(), false, List.of(),
                    "", emergency, draft.outOfScope(), 0);
        }
        int[] removed = {0};
        Map<String, Evidence> evidence = new HashMap<>();
        for (Evidence item : request.evidence()) {
            evidence.put(item.id(), item);
        }
        List<FieldNote> notes = new ArrayList<>();
        for (FieldNote note : orEmpty(draft.fieldNotes())) {
            if (supported(note, evidence)) {
                notes.add(note);
            } else {
                removed[0]++;
            }
        }
        List<Cause> causes = new ArrayList<>();
        for (Cause cause : orEmpty(draft.possibleCauses())) {
            if (causes.size() == MAX_CAUSES) {
                break;
            }
            if (hasDose(cause.name()) || hasDose(cause.reason())) {
                removed[0]++;
            } else {
                causes.add(cause);
            }
        }
        List<String> checks = new ArrayList<>();
        for (String check : orEmpty(draft.checkNext())) {
            if (checks.size() == MAX_CHECKS) {
                break;
            }
            if (hasDose(check)) {
                removed[0]++;
            } else {
                checks.add(check);
            }
        }
        String photoShows = dropDoseSentences(draft.photoShows(), removed);
        String expert = dropDoseSentences(draft.expertWhen(), removed);
        return new LensAnswer(true, "", photoShows, notes, causes, draft.canSuggestCauses() && !causes.isEmpty(),
                checks, expert, emergency, draft.outOfScope(), removed[0]);
    }

    private static boolean supported(FieldNote note, Map<String, Evidence> evidence) {
        if (note.text() == null || note.evidenceIds() == null || note.evidenceIds().isEmpty()) {
            return false;
        }
        StringBuilder allowed = new StringBuilder();
        for (String id : note.evidenceIds()) {
            Evidence item = evidence.get(id);
            if (item == null) {
                return false;
            }
            allowed.append(' ').append(item.label()).append(' ').append(item.value()).append(' ').append(item.date());
        }
        List<String> known = numbers(allowed.toString());
        for (String number : numbers(note.text())) {
            if (!known.contains(number)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> numbers(String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(normalizeDigits(text));
        while (matcher.find()) {
            found.add(matcher.group().replaceAll("\\.0+$", ""));
        }
        return found;
    }

    /** Urdu and Arabic-Indic digits become ASCII so numbers can be compared in any language. */
    static String normalizeDigits(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            if (c >= '۰' && c <= '۹') {
                out.append((char) ('0' + c - '۰'));
            } else if (c >= '٠' && c <= '٩') {
                out.append((char) ('0' + c - '٠'));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    static boolean hasDose(String text) {
        return text != null && DOSE.matcher(normalizeDigits(text).toLowerCase(Locale.ROOT)).find();
    }

    private static String dropDoseSentences(String text, int[] removed) {
        if (text == null || text.isBlank()) {
            return "";
        }
        StringBuilder kept = new StringBuilder();
        for (String sentence : text.split("(?<=[.!?۔])\\s*")) {
            if (hasDose(sentence)) {
                removed[0]++;
            } else if (!sentence.isBlank()) {
                kept.append(kept.length() == 0 ? "" : " ").append(sentence.strip());
            }
        }
        return kept.toString();
    }

    private static String clean(String text) {
        return text == null ? "" : text.strip();
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}

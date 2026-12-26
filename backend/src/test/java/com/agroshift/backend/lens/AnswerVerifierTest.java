package com.agroshift.backend.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.agroshift.backend.lens.LensModels.Cause;
import com.agroshift.backend.lens.LensModels.Evidence;
import com.agroshift.backend.lens.LensModels.FieldNote;
import com.agroshift.backend.lens.LensModels.LensAnswer;
import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnswerVerifierTest {
    private static final LensRequest REQUEST = new LensRequest("Why are leaves yellow?", "en", "wheat", "tillering",
            List.of(new Evidence("E1", "Rain in last 14 days", "42", "mm", "2026-11-20", "Open-Meteo"),
                    new Evidence("E2", "Highest temperature this week", "31", "C", "2026-11-23", "Open-Meteo")));

    private static LensDraft draft(List<FieldNote> notes, List<Cause> causes, List<String> checks, String expert) {
        return new LensDraft(true, "", "Yellow patches on older leaves", notes, causes, true, checks, expert, false, false);
    }

    @Test
    void keepsNotesThatUseKnownEvidenceAndMatchingNumbers() {
        LensAnswer answer = AnswerVerifier.verify(draft(List.of(new FieldNote("42 mm of rain fell in 14 days", List.of("E1"))),
                List.of(new Cause("Waterlogging", "Recent heavy rain")), List.of("Check the roots"), "If it spreads"), REQUEST);
        assertEquals(1, answer.fieldNotes().size());
        assertEquals(0, answer.removedClaims());
    }

    @Test
    void removesNotesWithUnknownEvidenceOrUnsupportedNumbers() {
        LensAnswer answer = AnswerVerifier.verify(draft(List.of(
                        new FieldNote("Soil moisture is low", List.of("E9")),
                        new FieldNote("90 mm of rain fell", List.of("E1")),
                        new FieldNote("It was humid", List.of())),
                List.of(new Cause("Rust", "Spots")), List.of(), ""), REQUEST);
        assertTrue(answer.fieldNotes().isEmpty());
        assertEquals(3, answer.removedClaims());
    }

    @Test
    void acceptsUrduDigitsWhenTheyMatchEvidence() {
        LensAnswer answer = AnswerVerifier.verify(draft(List.of(new FieldNote("پچھلے دنوں ۴۲ ملی میٹر بارش ہوئی", List.of("E1"))),
                List.of(), List.of(), ""), REQUEST);
        assertEquals(1, answer.fieldNotes().size());
    }

    @Test
    void removesAnyDoseAdvice() {
        LensAnswer answer = AnswerVerifier.verify(draft(List.of(),
                List.of(new Cause("Nitrogen shortage", "Spray 2 kg per acre of urea"), new Cause("Rust", "Orange spots")),
                List.of("Mix 50 ml in 10 litres of water", "Look under the leaves", "ایک بوری فی ایکڑ ڈالیں", "Use the dosage on the label"),
                "Apply 250 g per acre if it spreads"), REQUEST);
        assertEquals(1, answer.possibleCauses().size());
        assertEquals("Rust", answer.possibleCauses().get(0).name());
        assertEquals(List.of("Look under the leaves"), answer.checkNext());
        assertFalse(answer.expertWhen().contains("250"));
        assertEquals(5, answer.removedClaims());
    }

    @Test
    void poisoningWordsInTheQuestionAlwaysRaiseEmergency() {
        LensRequest poisoned = new LensRequest("My child drank pesticide, what to do", "en", "cotton", "", List.of());
        assertTrue(AnswerVerifier.verify(draft(List.of(), List.of(), List.of(), ""), poisoned).emergency());
        LensRequest urdu = new LensRequest("بکری نے زہر والا چارہ کھا لیا", "ur", "berseem", "", List.of());
        assertTrue(AnswerVerifier.verify(draft(List.of(), List.of(), List.of(), ""), urdu).emergency());
    }

    @Test
    void unusablePhotoReturnsOnlyARetakeInstruction() {
        LensDraft blurry = new LensDraft(false, "Hold the phone closer to one leaf", "Rust", List.of(),
                List.of(new Cause("Rust", "Guess")), true, List.of("Check"), "Soon", false, false);
        LensAnswer answer = AnswerVerifier.verify(blurry, REQUEST);
        assertFalse(answer.photoUsable());
        assertTrue(answer.possibleCauses().isEmpty());
        assertEquals("Hold the phone closer to one leaf", answer.retakeTip());
    }

    @Test
    void noCausesMeansCannotSuggestCausesAndListsAreCapped() {
        LensAnswer none = AnswerVerifier.verify(draft(List.of(), List.of(), List.of(), ""), REQUEST);
        assertFalse(none.canSuggestCauses());
        List<Cause> many = List.of(new Cause("A", "a"), new Cause("B", "b"), new Cause("C", "c"),
                new Cause("D", "d"), new Cause("E", "e"));
        assertEquals(4, AnswerVerifier.verify(draft(List.of(), many, List.of(), ""), REQUEST).possibleCauses().size());
    }
}

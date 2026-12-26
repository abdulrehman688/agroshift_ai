package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.LensDraft;
import com.agroshift.backend.lens.LensModels.LensRequest;

/** Looks at a cleaned photo with the field evidence and drafts an answer for the verifier. */
public interface LensAdvisor {
    LensDraft draft(byte[] jpeg, LensRequest request) throws LensUnavailableException;

    /** True when the AI provider may use submitted photos to improve its models, so farmer consent is required. */
    default boolean trainsOnInputs() {
        return false;
    }

    default String provider() {
        return "test";
    }

    final class LensUnavailableException extends Exception {
        public LensUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

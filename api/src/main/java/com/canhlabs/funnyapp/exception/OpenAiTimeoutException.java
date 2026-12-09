package com.canhlabs.funnyapp.exception;

import java.io.Serial;

/** The OpenAI call produced no first token in time, or exceeded the total time budget (maps to 504). */
public class OpenAiTimeoutException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 5127300481932764101L;

    public OpenAiTimeoutException(String message) {
        super(message);
    }
}

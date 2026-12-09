package com.canhlabs.funnyapp.exception;

import lombok.Getter;

import java.io.Serial;

/** OpenAI answered with an error status (429, 5xx, other 4xx) or the connection failed (status 0); maps to 502. */
@Getter
public class OpenAiUpstreamException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 8841230957712063319L;

    private final int status;

    public OpenAiUpstreamException(int status, String message) {
        super(message);
        this.status = status;
    }

    public OpenAiUpstreamException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }
}

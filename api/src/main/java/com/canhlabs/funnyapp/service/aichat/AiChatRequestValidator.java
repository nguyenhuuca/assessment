package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.exception.CustomException;
import org.springframework.http.HttpStatus;

import java.util.List;

/** Request-thread checks of a chat request: size and role limits. */
final class AiChatRequestValidator {

    static final int MAX_TEXT = 2000;
    static final int MAX_HISTORY = 6;

    private AiChatRequestValidator() {
    }

    static void validate(AiChatRequest request) {
        if (request == null || invalid(request.getMessage(), true)) {
            throw invalidRequest();
        }
        List<AiChatRequest.Turn> history = request.getHistory();
        if (history == null) {
            return;
        }
        if (history.size() > MAX_HISTORY) {
            throw invalidRequest();
        }
        for (AiChatRequest.Turn t : history) {
            if (t == null || !("user".equals(t.getRole()) || "assistant".equals(t.getRole()))
                    || invalid(t.getContent(), false)) {
                throw invalidRequest();
            }
        }
    }

    private static boolean invalid(String text, boolean mustHaveText) {
        return text == null || text.length() > MAX_TEXT || (mustHaveText && text.isBlank());
    }

    private static CustomException invalidRequest() {
        return CustomException.of(HttpStatus.BAD_REQUEST, 400, "error.aiChat.messageInvalid");
    }
}

package com.canhlabs.funnyapp.dto.aichat;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** Body of {@code POST /ai-chat/messages}: the new message plus up to 6 earlier turns. */
@Getter
@Setter
public class AiChatRequest {
    private String message;
    private List<Turn> history;

    /** One earlier turn; role is {@code user} or {@code assistant}. */
    @Getter
    @Setter
    public static class Turn {
        private String role;
        private String content;
    }
}

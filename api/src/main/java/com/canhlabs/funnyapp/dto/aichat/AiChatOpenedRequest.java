package com.canhlabs.funnyapp.dto.aichat;

import lombok.Getter;
import lombok.Setter;

/** Body of {@code POST /ai-chat/opened}. */
@Getter
@Setter
public class AiChatOpenedRequest {
    private Long videoId;
}

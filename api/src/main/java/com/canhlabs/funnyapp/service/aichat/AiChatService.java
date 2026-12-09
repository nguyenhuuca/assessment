package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.dto.aichat.AiChatRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Streams an AI chat answer (ADR-0044). */
public interface AiChatService {

    /**
     * Validates and runs the pre-stream checks on the calling thread (failures are thrown as CustomException),
     * then answers on a virtual thread through the returned emitter.
     */
    SseEmitter stream(UserDetailDto user, AiChatRequest request);
}

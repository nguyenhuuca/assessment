package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.aop.RateLimited;
import com.canhlabs.funnyapp.dto.aichat.AiChatOpenedRequest;
import com.canhlabs.funnyapp.dto.aichat.QuotaDto;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.webapi.ResultObjectInfo;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.service.aichat.AiChatQuotaService;
import com.canhlabs.funnyapp.service.aichat.QuotaStatus;
import com.canhlabs.funnyapp.utils.AppConstant;
import com.canhlabs.funnyapp.utils.AppUtils;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;

/** AI Video Chat endpoints (ADR-0044). Authenticated only; the user always comes from the JWT. */
@Slf4j
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/ai-chat")
public class AiChatController {

    private final AiChatQuotaService quotaService;
    private final Counter openedCounter;

    public AiChatController(AiChatQuotaService quotaService, ObjectProvider<MeterRegistry> meterRegistry) {
        this.quotaService = quotaService;
        // web slice tests have no MeterRegistry
        this.openedCounter = Counter.builder("ai.chat.suggestion.opened")
                .description("Suggested videos opened from AI chat")
                .register(meterRegistry.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Operation(summary = "AI chat quota", description = "Enabled flag, daily limit, used, remaining and reset time.")
    @GetMapping("/quota")
    @RateLimited(permit = 30)
    public ResponseEntity<ResultObjectInfo<QuotaDto>> quota() {
        QuotaStatus s = quotaService.status(currentUser());
        QuotaDto dto = QuotaDto.builder().enabled(s.enabled()).exempt(s.exempt()).limit(s.limit())
                .used(s.used()).remaining(s.remaining())
                .resetsAt(s.resetsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)).build();
        return ResponseEntity.ok(ResultObjectInfo.<QuotaDto>builder().status(ResultStatus.SUCCESS).data(dto).build());
    }

    @Operation(summary = "Suggestion opened", description = "Fire-and-forget log line and counter when a chat card is opened.")
    @PostMapping("/opened")
    @RateLimited(permit = 60)
    public ResponseEntity<Void> opened(@RequestBody(required = false) AiChatOpenedRequest request) {
        UserDetailDto user = currentUser();
        Long videoId = request == null ? null : request.getVideoId();
        if (videoId == null || videoId <= 0) {
            throw CustomException.of(HttpStatus.BAD_REQUEST, 400, "error.aiChat.invalidRequest");
        }
        log.info("AI_CHAT open video={} user={}", videoId, user.getId());
        openedCounter.increment();
        return ResponseEntity.noContent().build();
    }

    private static UserDetailDto currentUser() {
        UserDetailDto user = AppUtils.getCurrentUser();
        if (user == null || user.getId() == null) {
            throw CustomException.of(HttpStatus.UNAUTHORIZED, 401, "error.auth.required");
        }
        return user;
    }
}

package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient.ChatMessage;
import com.canhlabs.funnyapp.client.OpenAiClient.ToolCall;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.repo.VideoEmbeddingRepository.NearestRow;
import com.canhlabs.funnyapp.service.aichat.analytics.AdminAnalyticsTools;
import com.canhlabs.funnyapp.service.aichat.analytics.AnalyticsToolCatalog;
import com.canhlabs.funnyapp.utils.AdminRoles;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/** The function tools offered to the chat model and their dispatch. */
@Slf4j(topic = "com.canhlabs.funnyapp.service.aichat.AiChatServiceImpl")
@Component
class AiChatToolbox {

    private static final String FORBIDDEN = "{\"error\":\"forbidden\"}";

    private final AdminAnalyticsTools analyticsTools;
    private final HelpSearchTool helpTool;

    AiChatToolbox(AdminAnalyticsTools analyticsTools, HelpSearchTool helpTool) {
        this.analyticsTools = analyticsTools;
        this.helpTool = helpTool;
    }

    /** Tool schemas for one answer, or {@code null} when none are offered. */
    List<Map<String, Object>> offeredTools(boolean analytics, boolean help) {
        List<Map<String, Object>> tools = new ArrayList<>();
        if (help) {
            tools.add(HelpSearchTool.schema());
        }
        if (analytics) {
            tools.addAll(AnalyticsToolCatalog.tools());
        }
        return tools.isEmpty() ? null : tools;
    }

    /**
     * After a search_help call the next rounds get only id + title per candidate (HD-F2: fewer input tokens).
     * Returns true when the candidate block was replaced; the caller does it once per answer.
     */
    boolean compactAfterHelp(List<ChatMessage> messages, List<ToolCall> requested, List<NearestRow> candidates) {
        if (requested.stream().noneMatch(c -> HelpSearchTool.NAME.equals(c.name()))) {
            return false;
        }
        messages.set(AiChatPrompt.CANDIDATE_INDEX,
                new ChatMessage("system", AiChatPrompt.candidateBlock(candidates, true)));
        return true;
    }

    /** Runs one requested call; analytics tools stay admin-only whatever the model asks for. */
    String run(UserDetailDto user, ToolCall call, IntConsumer onEmbeddingTokens) {
        if (HelpSearchTool.NAME.equals(call.name())) {
            return helpTool.run(user, call.arguments(), onEmbeddingTokens);
        }
        if (!AdminRoles.isAdmin(user)) {
            log.warn("ai.analytics tool call dropped user={}", user.getId());
            return FORBIDDEN;
        }
        return analyticsTools.run(user, call.name(), call.arguments());
    }
}

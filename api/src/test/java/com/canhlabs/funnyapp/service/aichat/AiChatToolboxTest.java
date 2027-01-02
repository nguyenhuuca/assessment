package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.client.OpenAiClient.ChatMessage;
import com.canhlabs.funnyapp.client.OpenAiClient.ToolCall;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.service.aichat.analytics.AdminAnalyticsTools;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiChatToolboxTest {

    private final AdminAnalyticsTools analytics = mock(AdminAnalyticsTools.class);
    private final HelpSearchTool help = mock(HelpSearchTool.class);
    private final AiChatToolbox toolbox = new AiChatToolbox(analytics, help);
    private final UserDetailDto user = UserDetailDto.builder().id(7L).role("USER").build();
    private final UserDetailDto admin = UserDetailDto.builder().id(1L).role("ADMIN").build();

    @Test
    void offeredTools_followsTheFlags() {
        assertThat(toolbox.offeredTools(false, false)).isNull();
        assertThat(toolbox.offeredTools(false, true)).containsExactly(HelpSearchTool.schema());
        assertThat(toolbox.offeredTools(true, true)).hasSizeGreaterThan(1);
    }

    @Test
    void run_nonAdminAnalyticsCall_isForbidden() {
        assertThat(toolbox.run(user, new ToolCall("1", "revenue", "{}"), t -> { }))
                .isEqualTo("{\"error\":\"forbidden\"}");
        verifyNoInteractions(analytics);
    }

    @Test
    void run_dispatchesAnalyticsAndHelp() {
        when(analytics.run(admin, "revenue", "{}")).thenReturn("a");

        assertThat(toolbox.run(admin, new ToolCall("1", "revenue", "{}"), t -> { })).isEqualTo("a");
        toolbox.run(user, new ToolCall("2", HelpSearchTool.NAME, "{}"), t -> { });
        verify(help).run(org.mockito.ArgumentMatchers.eq(user), org.mockito.ArgumentMatchers.eq("{}"),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void compactAfterHelp_onlyForSearchHelp() {
        List<ChatMessage> messages = new ArrayList<>(List.of(
                new ChatMessage("system", "a"), new ChatMessage("system", "b"), new ChatMessage("user", "c")));
        List<ChatMessage> before = List.copyOf(messages);

        assertThat(toolbox.compactAfterHelp(messages, List.of(new ToolCall("1", "revenue", "{}")), List.of()))
                .isFalse();
        assertThat(messages).isEqualTo(before);
        assertThat(toolbox.compactAfterHelp(messages,
                List.of(new ToolCall("2", HelpSearchTool.NAME, "{}")), List.of())).isTrue();
        assertThat(messages.get(AiChatPrompt.CANDIDATE_INDEX)).isNotEqualTo(before.get(AiChatPrompt.CANDIDATE_INDEX));
    }
}

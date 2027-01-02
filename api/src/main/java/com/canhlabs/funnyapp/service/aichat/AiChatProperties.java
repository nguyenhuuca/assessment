package com.canhlabs.funnyapp.service.aichat;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** AI Video Chat (ADR-0044): {@code app.ai-chat.*}. */
@Getter
@Setter
@Configuration
@ConfigurationProperties("app.ai-chat")
public class AiChatProperties {
    private boolean enabled = false;
    private String chatModel = "gpt-4o-mini";
    private String embeddingModel = "text-embedding-3-small";
    /** Model that describes thumbnails; its summary joins the embedded text. */
    private String visionModel = "gpt-4o-mini";
    /** Writes AI thumbnail summaries in the embedding sweep. */
    private boolean summaryEnabled = true;
    /** Kill switch for the admin analytics tools in the chat (ADR-0045). */
    private boolean analyticsEnabled = true;
    /** Kill switch for the search_help tool in the chat (ADR-0045 amendment). */
    private boolean helpEnabled = true;
    /** Cosine distance above which a help chunk is not returned. */
    private double helpMaxDistance = 0.6;
    private int dimensions = 1536;
    private int topK = 10;
    private int maxSuggestions = 5;
    private int dailyLimit = 20;
    private int monthlyBudgetUsd = 10;
    private int maxStreams = 8;
    private Duration firstTokenTimeout = Duration.ofSeconds(20);
    private Duration totalTimeout = Duration.ofSeconds(60);
    private Price price = new Price();

    /** USD per 1M tokens, used for the cost estimate. */
    @Getter
    @Setter
    public static class Price {
        private double chatInput = 0.15;
        private double chatOutput = 0.60;
        private double embedding = 0.02;
    }
}

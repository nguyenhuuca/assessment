package com.canhlabs.funnyapp.service.aichat;

import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.entity.AiChatUsage;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.AiChatUsageRepository;
import com.canhlabs.funnyapp.service.user.FeatureFlagService;
import com.canhlabs.funnyapp.utils.AdminRoles;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Availability, daily quota, monthly cost cap, per-user lock and global stream counter for AI chat
 * (spec-ai-video-chat Rules 1, 4-7). Lock, counter and the month-cost cache live in this JVM; usage is in the DB.
 */
@Service
public class AiChatQuotaService {

    static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long COST_CACHE_TTL_MS = 60_000L;
    private static final long MICRO_USD_PER_USD = 1_000_000L;

    private final AppProperties props;
    private final AiChatUsageRepository usageRepo;
    private final FeatureFlagService featureFlagService;
    private final Clock clock;

    private final Set<Long> activeUsers = ConcurrentHashMap.newKeySet();
    private final AtomicInteger activeStreams = new AtomicInteger();
    private volatile long cachedMonthCost;
    private volatile long cachedAtMs = Long.MIN_VALUE / 2;
    private volatile LocalDate cachedMonthStart;

    @Autowired
    public AiChatQuotaService(AppProperties props, AiChatUsageRepository usageRepo,
                              FeatureFlagService featureFlagService) {
        this(props, usageRepo, featureFlagService, Clock.systemUTC());
    }

    AiChatQuotaService(AppProperties props, AiChatUsageRepository usageRepo,
                       FeatureFlagService featureFlagService, Clock clock) {
        this.props = props;
        this.usageRepo = usageRepo;
        this.featureFlagService = featureFlagService;
        this.clock = clock;
    }

    /** Quota view for the caller; call on the request thread (the feature flag uses the request identity). */
    @Transactional(readOnly = true)
    public QuotaStatus status(UserDetailDto user) {
        QuotaStatus s = snapshot(user);
        boolean enabled = s.enabled() && featureFlagService.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false);
        return new QuotaStatus(enabled, s.exempt(), s.limit(), s.used(), s.remaining(), s.resetsAt());
    }

    /** Quota numbers without the feature flag, so a streaming thread (no request identity) can call it. */
    @Transactional(readOnly = true)
    public QuotaStatus snapshot(UserDetailDto user) {
        AppProperties.AiChat cfg = props.getAiChat();
        int limit = cfg.getDailyLimit();
        int used = usedToday(user.getId());
        boolean enabled = cfg.isEnabled() && !capReached();
        return new QuotaStatus(enabled, AdminRoles.isAdmin(user), limit, used, Math.max(0, limit - used), resetsAt());
    }

    /** Pre-stream checks in the spec order: flag, kill switch / cap / streams, busy, daily quota. */
    @Transactional(readOnly = true)
    public void checkCanStart(UserDetailDto user) {
        AppProperties.AiChat cfg = props.getAiChat();
        if (!featureFlagService.isEnabled(AppConstant.Flags.AI_VIDEO_CHAT, false)) {
            throw CustomException.of(HttpStatus.FORBIDDEN, 403, "error.aiChat.notEnabled");
        }
        if (!cfg.isEnabled() || capReached() || activeStreams.get() >= cfg.getMaxStreams()) {
            throw CustomException.of(HttpStatus.SERVICE_UNAVAILABLE, 503, "error.aiChat.disabled");
        }
        if (activeUsers.contains(user.getId())) {
            throw CustomException.of(HttpStatus.CONFLICT, 409, "error.aiChat.busy");
        }
        if (!AdminRoles.isAdmin(user) && usedToday(user.getId()) >= cfg.getDailyLimit()) {
            String resetsAt = resetsAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            throw CustomException.of(HttpStatus.TOO_MANY_REQUESTS, 429, "error.aiChat.dailyLimit", resetsAt);
        }
    }

    /** Takes the per-user lock; false when that user already has a stream running. */
    public boolean tryLock(Long userId) {
        return activeUsers.add(userId);
    }

    public void unlock(Long userId) {
        activeUsers.remove(userId);
    }

    /**
     * Reserves one global stream slot atomically; false (nothing reserved) when max-streams are already running.
     * checkCanStart only reads the count for the early 503, so concurrent starts are capped here.
     */
    public boolean tryStartStream() {
        int max = props.getAiChat().getMaxStreams();
        if (activeStreams.incrementAndGet() > max) {
            activeStreams.decrementAndGet();
            return false;
        }
        return true;
    }

    public void streamEnded() {
        activeStreams.updateAndGet(n -> Math.max(0, n - 1));
    }

    /** Adds one call to the user's day row and refreshes the month cost cache. */
    @Transactional
    public void record(Long userId, boolean countMessage, long inTokens, long outTokens) {
        long cost = costMicroUsd(inTokens, outTokens);
        usageRepo.increment(userId, today(), countMessage ? 1 : 0, inTokens, outTokens, cost);
        refreshMonthCost();
    }

    /** Adds the embedding tokens of one chat message to the user's day row, priced at the embedding rate. */
    @Transactional
    public void recordEmbedding(Long userId, long tokens) {
        long cost = Math.round(tokens * props.getAiChat().getPrice().getEmbedding());
        usageRepo.increment(userId, today(), 0, tokens, 0, cost);
        refreshMonthCost();
    }

    /** Micro-USD of one chat call; the price is USD per 1M tokens, which equals micro-USD per token. */
    long costMicroUsd(long inTokens, long outTokens) {
        AppProperties.AiChat.Price price = props.getAiChat().getPrice();
        return Math.round(inTokens * price.getChatInput() + outTokens * price.getChatOutput());
    }

    private boolean capReached() {
        return monthCostMicroUsd() >= props.getAiChat().getMonthlyBudgetUsd() * MICRO_USD_PER_USD;
    }

    private long monthCostMicroUsd() {
        long now = clock.millis();
        LocalDate monthStart = today().withDayOfMonth(1);
        if (now - cachedAtMs >= COST_CACHE_TTL_MS || !monthStart.equals(cachedMonthStart)) {
            refreshMonthCost();
        }
        return cachedMonthCost;
    }

    private void refreshMonthCost() {
        LocalDate monthStart = today().withDayOfMonth(1);
        cachedMonthCost = usageRepo.monthCostMicroUsd(monthStart);
        cachedMonthStart = monthStart;
        cachedAtMs = clock.millis();
    }

    private int usedToday(Long userId) {
        return usageRepo.findByUserAndDate(userId, today()).map(AiChatUsage::getMessages).orElse(0);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(VN));
    }

    private OffsetDateTime resetsAt() {
        return today().plusDays(1).atStartOfDay(VN).toOffsetDateTime();
    }
}

package com.canhlabs.funnyapp.cache;

import com.canhlabs.funnyapp.client.GitHubIssueClient.IssueState;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/** Short-lived cache of GitHub issue states (issue number -> state); UNKNOWN is never stored. */
@Component
public class GitHubIssueStateCache {

    static final long TTL_MINUTES = 5;
    private static final int MAX_SIZE = 500;

    private final AppCache<Integer, IssueState> cache;

    public GitHubIssueStateCache(AppCacheFactory cacheFactory) {
        this.cache = cacheFactory.createCache(Duration.ofMinutes(TTL_MINUTES), MAX_SIZE);
    }

    public Optional<IssueState> get(int number) {
        return cache.get(number);
    }

    public void put(int number, IssueState state) {
        if (state != null && state != IssueState.UNKNOWN) {
            cache.put(number, state);
        }
    }
}

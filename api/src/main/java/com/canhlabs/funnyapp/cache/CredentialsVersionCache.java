package com.canhlabs.funnyapp.cache;

import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.repo.UserRepo;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Short-lived cache of {@code users.credentials_version} (userId -> version), used by the JWT filter to reject
 * tokens issued before a password change (ADR-0018 option D2). Entries expire 60 s after write, so other
 * instances converge within a minute; the instance that handles the change evicts immediately.
 */
@Component
public class CredentialsVersionCache {

    static final long TTL_SECONDS = 60;
    private static final int MAX_SIZE = 50_000;

    private final UserRepo userRepo;
    private final AppCache<Long, Integer> cache;

    public CredentialsVersionCache(UserRepo userRepo, AppCacheFactory cacheFactory) {
        this.userRepo = userRepo;
        this.cache = cacheFactory.createCache(Duration.ofSeconds(TTL_SECONDS), MAX_SIZE);
    }

    /**
     * @return the current credentials version of the user; 0 when the user cannot be found
     */
    public int currentVersion(Long userId) {
        if (userId == null) {
            return 0;
        }
        Optional<Integer> cached = cache.get(userId);
        if (cached.isPresent()) {
            return cached.get();
        }
        User user = userRepo.findAllById(userId);
        int version = user != null ? user.getCredentialsVersion() : 0;
        cache.put(userId, version);
        return version;
    }

    public void evict(Long userId) {
        if (userId != null) {
            cache.invalidate(userId);
        }
    }
}

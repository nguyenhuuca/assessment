package com.canhlabs.funnyapp.service.collection;

import com.canhlabs.funnyapp.service.support.Converter;
import com.canhlabs.funnyapp.cache.CollectionCache;
import com.canhlabs.funnyapp.dto.collection.CollectionDto;
import com.canhlabs.funnyapp.dto.collection.CollectionRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.entity.VideoCollection;
import com.canhlabs.funnyapp.enums.CollectionVisibility;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoCollectionItemRepository;
import com.canhlabs.funnyapp.repo.VideoCollectionItemRepository.Cover;
import com.canhlabs.funnyapp.repo.VideoCollectionItemRepository.ItemCounts;
import com.canhlabs.funnyapp.repo.VideoCollectionRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.utils.AppUtils;
import com.canhlabs.funnyapp.utils.NotificationText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoCollectionServiceImpl implements VideoCollectionService {

    public static final String DEFAULT_NAME = "Xem sau";
    static final int MAX_COLLECTIONS_PER_USER = 50;
    static final int MAX_ITEMS_PER_COLLECTION = 500;
    static final int MAX_PAGE_SIZE = 50;
    private static final String NAME_TAKEN = "error.collection.nameTaken";

    private final VideoCollectionRepository collectionRepository;
    private final VideoCollectionItemRepository itemRepository;
    private final VideoSourceRepository videoSourceRepository;
    private final UserRepo userRepo;
    private final HlsPlaybackService hlsPlaybackService;
    /** Public list + public collection video pages (admins bypass the list: they also see empty ones and counts). */
    private final CollectionCache collectionCache;
    private final PlatformTransactionManager transactionManager;

    @Override
    @Transactional
    public List<CollectionDto> getMine() {
        UserDetailDto user = requireUser();
        ensureDefault(user.getId());
        boolean admin = isAdmin(user.getId());
        return toDtos(collectionRepository.findManageable(user.getId(), admin), c -> true);
    }

    @Override
    public List<CollectionDto> getPublic() {
        // No transaction on a cache hit: a guest reading the cached list takes no DB connection
        UserDetailDto user = AppUtils.getCurrentUser();
        if (user != null && user.getId() != null && Boolean.TRUE.equals(readTx().execute(st -> isAdmin(user.getId())))) {
            return readTx().execute(st -> loadPublic(true));
        }
        return collectionCache.publicList().orElseGet(() -> {
            List<CollectionDto> fresh = readTx().execute(st -> loadPublic(false));
            collectionCache.putPublicList(fresh);
            return fresh;
        });
    }

    private List<CollectionDto> loadPublic(boolean admin) {
        return toDtos(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC), c -> admin)
                .stream()
                .filter(dto -> admin || dto.getItemCount() > 0)
                .toList();
    }

    @Override
    @Transactional
    public CollectionDto create(CollectionRequest request) {
        UserDetailDto user = requireUser();
        Long userId = user.getId();
        ensureDefault(userId);
        String name = normalizeName(request.getName());
        CollectionVisibility visibility = request.getVisibility() == null ? CollectionVisibility.PRIVATE : request.getVisibility();
        if (visibility == CollectionVisibility.PUBLIC && !isAdmin(userId)) {
            throw error(HttpStatus.FORBIDDEN, "error.collection.adminOnlyCreatePublic");
        }
        requireCollectionSlot(userId);
        requireUniqueName(userId, name, visibility, null);

        VideoCollection collection = new VideoCollection();
        collection.setUserId(userId);
        collection.setName(name);
        collection.setVisibility(visibility);
        VideoCollection saved = saveUnique(collection);
        evictPublicIf(saved);
        log.info("Collection {} created by user {} ({})", saved.getId(), userId, visibility);
        return toDtos(List.of(saved), c -> true).getFirst();
    }

    @Override
    @Transactional
    public CollectionDto update(UUID id, CollectionRequest request) {
        UserDetailDto user = requireUser();
        boolean admin = isAdmin(user.getId());
        VideoCollection collection = requireManageable(id, user.getId(), admin);
        if (collection.isDefault()) {
            throw error(HttpStatus.BAD_REQUEST, "error.collection.defaultImmutable");
        }
        CollectionVisibility visibility = request.getVisibility() == null ? collection.getVisibility() : request.getVisibility();
        if (visibility == CollectionVisibility.PUBLIC && !admin) {
            throw error(HttpStatus.FORBIDDEN, "error.collection.adminOnlyMakePublic");
        }
        boolean wasPublic = collection.getVisibility() == CollectionVisibility.PUBLIC;
        // Making another admin's public collection private would strand it in their private list,
        // out of reach of the admin who made the change: the actor takes it over instead.
        Long ownerId = collection.getUserId();
        if (wasPublic && visibility == CollectionVisibility.PRIVATE && !Objects.equals(ownerId, user.getId())) {
            ownerId = user.getId();
            requireCollectionSlot(ownerId);
        }
        String name = request.getName() == null ? collection.getName() : normalizeName(request.getName());
        requireUniqueName(ownerId, name, visibility, collection.getId());

        if (!Objects.equals(ownerId, collection.getUserId())) {
            log.info("Collection {} taken over by user {} from user {} (made private)", id, ownerId, collection.getUserId());
            collection.setUserId(ownerId);
        }
        collection.setName(name);
        collection.setVisibility(visibility);
        VideoCollection saved = saveUnique(collection);
        if (wasPublic) {
            collectionCache.invalidateAll();
        }
        evictPublicIf(saved);
        return toDtos(List.of(saved), c -> true).getFirst();
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        UserDetailDto user = requireUser();
        VideoCollection collection = requireManageable(id, user.getId(), isAdmin(user.getId()));
        if (collection.isDefault()) {
            throw error(HttpStatus.BAD_REQUEST, "error.collection.defaultUndeletable");
        }
        collectionRepository.delete(collection);
        evictPublicIf(collection);
        log.info("Collection {} deleted by user {}", id, user.getId());
    }

    @Override
    public Page<VideoDto> getVideos(UUID id, int page, int size) {
        // A collection never holds more than MAX_ITEMS_PER_COLLECTION rows, so deeper pages are always empty
        PageRequest pageable = PageRequest.of(Math.clamp(page, 0, MAX_ITEMS_PER_COLLECTION), Math.clamp(size, 1, MAX_PAGE_SIZE));
        boolean hlsEnabled = hlsPlaybackService.hlsEnabled();
        // Only PUBLIC collections are cached (same page for everyone); the DTO's hlsUrl depends on the flag
        String key = id + ":" + pageable.getPageNumber() + ":" + pageable.getPageSize() + ":" + hlsEnabled;
        return collectionCache.videoPage(key).orElseGet(() -> readTx().execute(st -> {
            UserDetailDto user = AppUtils.getCurrentUser();
            Long userId = user == null ? null : user.getId();
            VideoCollection collection = collectionRepository.findById(id)
                    .filter(c -> c.getVisibility() == CollectionVisibility.PUBLIC || Objects.equals(c.getUserId(), userId))
                    .orElseThrow(this::notFound);
            Page<VideoDto> result = itemRepository.findVisibleVideos(collection.getId(), pageable)
                    .map(v -> Converter.toVideoDto(v, hlsEnabled));
            if (collection.getVisibility() == CollectionVisibility.PUBLIC) {
                collectionCache.putVideoPage(key, result);
            }
            return result;
        }));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> getVideoIds(UUID id) {
        UserDetailDto user = requireUser();
        VideoCollection collection = requireManageable(id, user.getId(), isAdmin(user.getId()), false);
        return itemRepository.findVideoIds(collection.getId());
    }

    @Override
    @Transactional
    public boolean addVideo(UUID id, Long videoId) {
        UserDetailDto user = requireUser();
        VideoCollection collection = requireManageable(id, user.getId(), isAdmin(user.getId()));
        if (videoId == null || !videoSourceRepository.existsByIdAndVisibilityNotAndStatus(videoId, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)) {
            throw error(HttpStatus.NOT_FOUND, "error.video.notFound");
        }
        if (itemRepository.countItems(collection.getId()) >= MAX_ITEMS_PER_COLLECTION) {
            throw error(HttpStatus.CONFLICT, "error.collection.full", MAX_ITEMS_PER_COLLECTION);
        }
        if (itemRepository.addItem(collection.getId(), videoId) > 0) {
            touch(collection);
            evictPublicIf(collection);
            return true;
        }
        return false;
    }

    @Override
    @Transactional(readOnly = true)
    public void requireManageable(UUID id) {
        UserDetailDto user = requireUser();
        requireManageable(id, user.getId(), isAdmin(user.getId()), false);
    }

    @Override
    @Transactional
    public void removeVideo(UUID id, Long videoId) {
        UserDetailDto user = requireUser();
        VideoCollection collection = requireManageable(id, user.getId(), isAdmin(user.getId()));
        if (itemRepository.removeItem(collection.getId(), videoId) > 0) {
            touch(collection);
            evictPublicIf(collection);
        }
    }

    @Override
    @Transactional
    public void moveVideo(UUID id, Long videoId, Long afterVideoId) {
        UserDetailDto user = requireUser();
        VideoCollection collection = requireManageable(id, user.getId(), isAdmin(user.getId()));
        if (videoId != null && videoId.equals(afterVideoId)) {
            throw error(HttpStatus.BAD_REQUEST, "error.collection.moveInvalid");
        }
        List<Long> current = itemRepository.findOrderedVideoIds(collection.getId());
        if (!current.contains(videoId) || (afterVideoId != null && !current.contains(afterVideoId))) {
            throw error(HttpStatus.NOT_FOUND, "error.collection.itemNotFound");
        }
        List<Long> moved = new ArrayList<>(current);
        moved.remove(videoId);
        moved.add(afterVideoId == null ? 0 : moved.indexOf(afterVideoId) + 1, videoId);
        if (moved.equals(current)) {
            return;
        }
        itemRepository.renumber(collection.getId(), moved.toArray(new Long[0]));
        evictPublicIf(collection);
    }

    @Override
    @Transactional
    public List<UUID> getMembership(Long videoId) {
        UserDetailDto user = requireUser();
        ensureDefault(user.getId());
        List<UUID> ids = collectionRepository.findManageable(user.getId(), isAdmin(user.getId())).stream()
                .map(VideoCollection::getId)
                .toList();
        if (videoId == null || ids.isEmpty()) {
            return List.of();
        }
        return itemRepository.findCollectionIdsContaining(videoId, ids).stream().map(UUID::fromString).toList();
    }

    // ---- helpers ----

    private void ensureDefault(Long userId) {
        if (collectionRepository.findByUserIdAndIsDefaultTrue(userId).isEmpty()) {
            collectionRepository.insertDefaultIfMissing(userId, DEFAULT_NAME);
        }
    }

    /** Read from the DB, not the JWT: a token issued before a demotion still carries the old role. */
    private boolean isAdmin(Long userId) {
        return userRepo.findById(userId)
                .map(User::getRole)
                .map(role -> role == UserRole.ADMIN || role == UserRole.SUPER_ADMIN)
                .orElse(false);
    }

    private VideoCollection requireManageable(UUID id, Long userId, boolean admin) {
        return requireManageable(id, userId, admin, true);
    }

    /**
     * PUBLIC: any admin manages it. PRIVATE: owner only. Anything else answers 404 so ids cannot be probed.
     * Writes lock the row ({@code forUpdate}) so concurrent adds cannot overshoot the item cap.
     */
    private VideoCollection requireManageable(UUID id, Long userId, boolean admin, boolean forUpdate) {
        return (forUpdate ? collectionRepository.findByIdForUpdate(id) : collectionRepository.findById(id))
                .filter(c -> c.getVisibility() == CollectionVisibility.PUBLIC ? admin : Objects.equals(c.getUserId(), userId))
                .orElseThrow(this::notFound);
    }

    /** Locks the owner row first: two concurrent creates would otherwise both pass the count check. */
    private void requireCollectionSlot(Long ownerId) {
        collectionRepository.lockOwner(ownerId);
        if (collectionRepository.countByUserId(ownerId) >= MAX_COLLECTIONS_PER_USER) {
            throw error(HttpStatus.CONFLICT, "error.collection.limitReached", MAX_COLLECTIONS_PER_USER);
        }
    }

    private TransactionTemplate readTx() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        return tx;
    }

    private void evictPublicIf(VideoCollection collection) {
        if (collection.getVisibility() == CollectionVisibility.PUBLIC) {
            collectionCache.invalidateAll();
        }
    }

    private void requireUniqueName(Long ownerId, String name, CollectionVisibility visibility, UUID excludeId) {
        boolean ownerClash = excludeId == null
                ? collectionRepository.existsByUserIdAndNameIgnoreCase(ownerId, name)
                : collectionRepository.existsByUserIdAndNameIgnoreCaseAndIdNot(ownerId, name, excludeId);
        boolean publicClash = visibility == CollectionVisibility.PUBLIC && (excludeId == null
                ? collectionRepository.existsByVisibilityAndNameIgnoreCase(CollectionVisibility.PUBLIC, name)
                : collectionRepository.existsByVisibilityAndNameIgnoreCaseAndIdNot(CollectionVisibility.PUBLIC, name, excludeId));
        if (ownerClash || publicClash) {
            throw error(HttpStatus.CONFLICT, NAME_TAKEN);
        }
    }

    /** The unique indexes are the source of truth; the exists-checks above only give a friendlier message. */
    private VideoCollection saveUnique(VideoCollection collection) {
        try {
            return collectionRepository.saveAndFlush(collection);
        } catch (DataIntegrityViolationException e) {
            throw error(HttpStatus.CONFLICT, NAME_TAKEN);
        }
    }

    private void touch(VideoCollection collection) {
        collection.setUpdatedAt(Instant.now());
        collectionRepository.save(collection);
    }

    /** NFC so composed and decomposed Vietnamese spell the same name; whitespace runs collapse to one space. */
    static String normalizeName(String raw) {
        String name = raw == null ? "" : Normalizer.normalize(raw, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw error(HttpStatus.BAD_REQUEST, "error.collection.nameInvalidChars");
        }
        if (name.isEmpty() || name.length() > CollectionRequest.MAX_NAME) {
            throw error(HttpStatus.BAD_REQUEST, "error.collection.nameLength", CollectionRequest.MAX_NAME);
        }
        return name;
    }

    private List<CollectionDto> toDtos(List<VideoCollection> collections, Predicate<VideoCollection> canManage) {
        if (collections.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = collections.stream().map(VideoCollection::getId).toList();
        Map<String, ItemCounts> counts = itemRepository.countByCollection(ids).stream()
                .collect(Collectors.toMap(ItemCounts::getCollectionId, Function.identity()));
        Map<String, Cover> covers = itemRepository.findCovers(ids).stream()
                .collect(Collectors.toMap(Cover::getCollectionId, Function.identity()));
        Map<Long, String> owners = ownerNames(collections.stream().map(VideoCollection::getUserId).collect(Collectors.toSet()));

        return collections.stream().map(c -> {
            String key = c.getId().toString();
            ItemCounts count = counts.get(key);
            Cover cover = covers.get(key);
            boolean manage = canManage.test(c);
            return CollectionDto.builder()
                    .id(c.getId())
                    .name(c.getName())
                    .visibility(c.getVisibility())
                    .isDefault(c.isDefault())
                    .ownerName(owners.get(c.getUserId()))
                    .itemCount(count == null ? 0 : count.getVisibleCount())
                    .unavailableCount(manage ? (count == null ? 0L : count.getUnavailableCount()) : null)
                    .coverVideoId(cover == null ? null : cover.getVideoId())
                    .coverFileId(cover == null ? null : cover.getFileId())
                    .canManage(manage)
                    .updatedAt(c.getUpdatedAt())
                    .build();
        }).toList();
    }

    private Map<Long, String> ownerNames(Collection<Long> userIds) {
        return userRepo.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> Objects.toString(NotificationText.actorDisplay(u.getUserName()), "")));
    }

    private UserDetailDto requireUser() {
        UserDetailDto user = AppUtils.getCurrentUser();
        if (user == null || user.getId() == null) {
            throw error(HttpStatus.UNAUTHORIZED, "error.auth.required");
        }
        return user;
    }

    private CustomException notFound() {
        return error(HttpStatus.NOT_FOUND, "error.collection.notFound");
    }

    private static CustomException error(HttpStatus status, String messageKey, Object... args) {
        return CustomException.of(status, status.value(), messageKey, args);
    }
}

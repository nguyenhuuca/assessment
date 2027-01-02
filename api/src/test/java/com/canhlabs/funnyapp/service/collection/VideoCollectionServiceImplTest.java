package com.canhlabs.funnyapp.service.collection;

import com.canhlabs.funnyapp.cache.TestCaches;
import com.canhlabs.funnyapp.dto.collection.CollectionDto;
import com.canhlabs.funnyapp.dto.collection.CollectionRequest;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.entity.VideoCollection;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.enums.CollectionVisibility;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.enums.HlsStatus;
import com.canhlabs.funnyapp.cache.CollectionCache;
import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.enums.VideoStatus;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.service.video.HlsPlaybackService;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.repo.VideoCollectionItemRepository;
import com.canhlabs.funnyapp.repo.VideoCollectionRepository;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VideoCollectionServiceImplTest {

    private static final long USER = 7L;
    private static final long OTHER = 8L;

    @Mock VideoCollectionRepository collectionRepository;
    @Mock VideoCollectionItemRepository itemRepository;
    @Mock VideoSourceRepository videoSourceRepository;
    @Mock UserRepo userRepo;
    @Mock HlsPlaybackService hlsPlaybackService;
    @Mock PlatformTransactionManager transactionManager;
    final FeedCache feedCache = new FeedCache(TestCaches.factory());
    @Spy CollectionCache collectionCache = new CollectionCache(Duration.ofMinutes(10), feedCache, TestCaches.factory());
    @InjectMocks VideoCollectionServiceImpl service;

    @BeforeEach
    void setUp() {
        when(collectionRepository.findByUserIdAndIsDefaultTrue(anyLong())).thenReturn(Optional.of(new VideoCollection()));
        when(itemRepository.countByCollection(anyCollection())).thenReturn(List.of());
        when(itemRepository.findCovers(anyCollection())).thenReturn(List.of());
        when(collectionRepository.saveAndFlush(any())).thenAnswer(inv -> {
            VideoCollection c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId(UUID.randomUUID());
            }
            return c;
        });
        role(USER, UserRole.USER);
        role(OTHER, UserRole.USER);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void login(long id) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("u", null, List.of());
        auth.setDetails(UserDetailDto.builder().id(id).email("user" + id + "@x.com").build());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private void role(long id, UserRole role) {
        User u = new User();
        u.setId(id);
        u.setUserName("user" + id + "@x.com");
        u.setRole(role);
        when(userRepo.findById(id)).thenReturn(Optional.of(u));
        when(userRepo.findAllById(org.mockito.ArgumentMatchers.<Iterable<Long>>any())).thenReturn(List.of(u));
    }

    private VideoCollection stored(long owner, CollectionVisibility visibility, boolean isDefault) {
        VideoCollection c = new VideoCollection();
        c.setId(UUID.randomUUID());
        c.setUserId(owner);
        c.setName("C-" + owner);
        c.setVisibility(visibility);
        c.setDefault(isDefault);
        when(collectionRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(collectionRepository.findByIdForUpdate(c.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run)
                .isInstanceOf(CustomException.class)
                .extracting(e -> ((CustomException) e).getStatus())
                .isEqualTo(status);
    }

    private static CollectionRequest req(String name, CollectionVisibility visibility) {
        return CollectionRequest.builder().name(name).visibility(visibility).build();
    }

    // ---- reads ----

    @Test
    void getMine_requiresLogin() {
        assertStatus(service::getMine, HttpStatus.UNAUTHORIZED);
    }

    @Test
    void getMine_createsDefaultWhenMissing_andAdminsIncludePublic() {
        login(USER);
        role(USER, UserRole.ADMIN);
        when(collectionRepository.findByUserIdAndIsDefaultTrue(USER)).thenReturn(Optional.empty());
        VideoCollection def = stored(USER, CollectionVisibility.PRIVATE, true);
        when(collectionRepository.findManageable(USER, true)).thenReturn(List.of(def));

        List<CollectionDto> result = service.getMine();

        verify(collectionRepository).insertDefaultIfMissing(USER, VideoCollectionServiceImpl.DEFAULT_NAME);
        assertThat(result).singleElement().satisfies(d -> {
            assertThat(d.isDefault()).isTrue();
            assertThat(d.isCanManage()).isTrue();
            assertThat(d.getUnavailableCount()).isZero();
            assertThat(d.getOwnerName()).isEqualTo("user7");
        });
    }

    @Test
    void getMine_existingDefault_isNotRecreated() {
        login(USER);
        when(collectionRepository.findManageable(USER, false)).thenReturn(List.of());

        assertThat(service.getMine()).isEmpty();
        verify(collectionRepository, never()).insertDefaultIfMissing(anyLong(), anyString());
    }

    @Test
    void getPublic_guestSeesNonEmptyOnly_andNoUnavailableCount() {
        VideoCollection full = stored(OTHER, CollectionVisibility.PUBLIC, false);
        VideoCollection empty = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC))
                .thenReturn(List.of(full, empty));
        when(itemRepository.countByCollection(anyCollection())).thenReturn(List.of(counts(full.getId(), 3, 2)));
        when(itemRepository.findCovers(anyCollection())).thenReturn(List.of(cover(full.getId(), 5L, "f5")));

        List<CollectionDto> result = service.getPublic();

        assertThat(result).singleElement().satisfies(d -> {
            assertThat(d.getId()).isEqualTo(full.getId());
            assertThat(d.getItemCount()).isEqualTo(3);
            assertThat(d.getUnavailableCount()).isNull();
            assertThat(d.isCanManage()).isFalse();
            assertThat(d.getCoverFileId()).isEqualTo("f5");
            assertThat(d.getCoverVideoId()).isEqualTo(5L);
        });
    }

    @Test
    void getPublic_adminSeesEmptyAndUnavailableCount() {
        login(USER);
        role(USER, UserRole.SUPER_ADMIN);
        VideoCollection full = stored(OTHER, CollectionVisibility.PUBLIC, false);
        VideoCollection empty = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC))
                .thenReturn(List.of(full, empty));
        when(itemRepository.countByCollection(anyCollection())).thenReturn(List.of(counts(full.getId(), 3, 2)));

        List<CollectionDto> result = service.getPublic();

        assertThat(result).hasSize(2);
        assertThat(result.getFirst().getUnavailableCount()).isEqualTo(2L);
        assertThat(result.getFirst().isCanManage()).isTrue();
    }

    @Test
    void getVideos_privateOfAnotherUser_is404_publicIsOpenToGuests() {
        VideoCollection priv = stored(OTHER, CollectionVisibility.PRIVATE, false);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        VideoSource v = VideoSource.builder().id(5L).sourceId("f5").title("t").status(VideoStatus.PUBLISHED).build();
        when(itemRepository.findVisibleVideos(eq(pub.getId()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v), PageRequest.of(0, 50), 1));

        assertStatus(() -> service.getVideos(priv.getId(), 0, 10), HttpStatus.NOT_FOUND);
        Page<VideoDto> page = service.getVideos(pub.getId(), -3, 999);

        assertThat(page.getContent()).singleElement().extracting(VideoDto::getFileId).isEqualTo("f5");
        verify(itemRepository).findVisibleVideos(pub.getId(), PageRequest.of(0, VideoCollectionServiceImpl.MAX_PAGE_SIZE));
    }

    @Test
    void getVideos_readsHlsFlagOnce_andOffMeansNoHlsUrl() {
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        VideoSource a = VideoSource.builder().id(1L).sourceId("a").hlsStatus(HlsStatus.READY).build();
        VideoSource b = VideoSource.builder().id(2L).sourceId("b").hlsStatus(HlsStatus.READY).build();
        when(itemRepository.findVisibleVideos(eq(pub.getId()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(a, b), PageRequest.of(0, 50), 2));

        when(hlsPlaybackService.hlsEnabled()).thenReturn(true);
        assertThat(service.getVideos(pub.getId(), 0, 10).getContent()).allSatisfy(v -> assertThat(v.getHlsUrl()).isNotNull());
        verify(hlsPlaybackService, times(1)).hlsEnabled();

        when(hlsPlaybackService.hlsEnabled()).thenReturn(false);
        assertThat(service.getVideos(pub.getId(), 0, 10).getContent()).allSatisfy(v -> assertThat(v.getHlsUrl()).isNull());
    }

    @Test
    void getVideos_ownerReadsPrivate() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findVisibleVideos(eq(mine.getId()), any(Pageable.class))).thenReturn(Page.empty());

        assertThat(service.getVideos(mine.getId(), 0, 10)).isEmpty();
    }

    @Test
    void getVideos_deepPageIsClamped_toTheItemCap() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findVisibleVideos(eq(mine.getId()), any(Pageable.class))).thenReturn(Page.empty());

        service.getVideos(mine.getId(), 1_000_000, 0);

        verify(itemRepository).findVisibleVideos(mine.getId(),
                PageRequest.of(VideoCollectionServiceImpl.MAX_ITEMS_PER_COLLECTION, 1));
    }

    @Test
    void getPublic_guestListIsCached_untilAPublicCollectionChanges() {
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC)).thenReturn(List.of(pub));
        when(itemRepository.countByCollection(anyCollection())).thenReturn(List.of(counts(pub.getId(), 1, 0)));

        service.getPublic();
        service.getPublic();
        verify(collectionRepository, times(1)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);

        login(USER);
        role(USER, UserRole.ADMIN);
        when(videoSourceRepository.existsByIdAndVisibilityNotAndStatus(5L, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)).thenReturn(true);
        when(itemRepository.addItem(pub.getId(), 5L)).thenReturn(1);
        service.addVideo(pub.getId(), 5L);
        SecurityContextHolder.clearContext();

        service.getPublic();
        verify(collectionRepository, times(2)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);
    }

    @Test
    void getPublic_privateWrites_doNotEvictTheCache() {
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC)).thenReturn(List.of());
        service.getPublic();

        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.removeItem(mine.getId(), 5L)).thenReturn(1);
        service.removeVideo(mine.getId(), 5L);
        SecurityContextHolder.clearContext();

        service.getPublic();
        verify(collectionRepository, times(1)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);
    }

    @Test
    void getVideoIds_managerOnly() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        VideoCollection other = stored(OTHER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findVideoIds(mine.getId())).thenReturn(List.of(5L, 6L));

        assertThat(service.getVideoIds(mine.getId())).containsExactly(5L, 6L);
        assertStatus(() -> service.getVideoIds(other.getId()), HttpStatus.NOT_FOUND);
        verify(collectionRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void getVideoIds_requiresLogin() {
        assertStatus(() -> service.getVideoIds(UUID.randomUUID()), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void requireManageable_managerOnly_withoutLocking() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        VideoCollection other = stored(OTHER, CollectionVisibility.PRIVATE, false);

        service.requireManageable(mine.getId());
        assertStatus(() -> service.requireManageable(other.getId()), HttpStatus.NOT_FOUND);
        verify(collectionRepository, never()).findByIdForUpdate(any());
    }

    // ---- create ----

    @Test
    void create_locksOwnerBeforeCountingTheCap() {
        login(USER);

        service.create(req("x", null));

        var order = inOrder(collectionRepository);
        order.verify(collectionRepository).lockOwner(USER);
        order.verify(collectionRepository).countByUserId(USER);
        order.verify(collectionRepository).saveAndFlush(any());
    }

    @Test
    void normalizeName_collapsesWhitespace_andUsesNfc() {
        String decomposed = "Ha\u0300i"; // "Hài" with a combining grave accent
        assertThat(VideoCollectionServiceImpl.normalizeName(" a \t  b ")).isEqualTo("a b");
        assertThat(VideoCollectionServiceImpl.normalizeName(decomposed)).isEqualTo("H\u00e0i");
    }

    @Test
    void normalizeName_rejectsTooLongAndControlCharacters() {
        assertStatus(() -> VideoCollectionServiceImpl.normalizeName("x".repeat(CollectionRequest.MAX_NAME + 1)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> VideoCollectionServiceImpl.normalizeName("bad\u0000name"), HttpStatus.BAD_REQUEST);
        assertThat(VideoCollectionServiceImpl.normalizeName("x".repeat(CollectionRequest.MAX_NAME))).hasSize(CollectionRequest.MAX_NAME);
    }

    @Test
    void create_privateTrimsName() {
        login(USER);

        CollectionDto dto = service.create(req("  Hài   hước ", null));

        assertThat(dto.getName()).isEqualTo("Hài hước");
        assertThat(dto.getVisibility()).isEqualTo(CollectionVisibility.PRIVATE);
    }

    @Test
    void create_blankName_is400() {
        login(USER);
        assertStatus(() -> service.create(req("   ", null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.create(req(null, null)), HttpStatus.BAD_REQUEST);
    }

    @Test
    void create_publicByNonAdmin_is403() {
        login(USER);
        assertStatus(() -> service.create(req("Hot", CollectionVisibility.PUBLIC)), HttpStatus.FORBIDDEN);
        verify(collectionRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_publicByAdmin_checksGlobalPublicName() {
        login(USER);
        role(USER, UserRole.ADMIN);
        when(collectionRepository.existsByVisibilityAndNameIgnoreCase(CollectionVisibility.PUBLIC, "Hot")).thenReturn(true);

        assertStatus(() -> service.create(req("Hot", CollectionVisibility.PUBLIC)), HttpStatus.CONFLICT);
    }

    @Test
    void create_duplicateOwnName_is409() {
        login(USER);
        when(collectionRepository.existsByUserIdAndNameIgnoreCase(USER, "xem sau")).thenReturn(true);
        assertStatus(() -> service.create(req("xem sau", null)), HttpStatus.CONFLICT);
    }

    @Test
    void create_overCap_is409() {
        login(USER);
        when(collectionRepository.countByUserId(USER)).thenReturn((long) VideoCollectionServiceImpl.MAX_COLLECTIONS_PER_USER);
        assertStatus(() -> service.create(req("x", null)), HttpStatus.CONFLICT);
    }

    @Test
    void create_raceOnUniqueIndex_is409() {
        login(USER);
        org.mockito.Mockito.doThrow(new DataIntegrityViolationException("dup")).when(collectionRepository).saveAndFlush(any());
        assertStatus(() -> service.create(req("x", null)), HttpStatus.CONFLICT);
    }

    // ---- update / delete ----

    @Test
    void update_defaultCollection_is400() {
        login(USER);
        VideoCollection def = stored(USER, CollectionVisibility.PRIVATE, true);
        assertStatus(() -> service.update(def.getId(), req("new", null)), HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.delete(def.getId()), HttpStatus.BAD_REQUEST);
    }

    @Test
    void update_foreignPrivate_is404() {
        login(USER);
        VideoCollection other = stored(OTHER, CollectionVisibility.PRIVATE, false);
        assertStatus(() -> service.update(other.getId(), req("x", null)), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.delete(other.getId()), HttpStatus.NOT_FOUND);
    }

    @Test
    void update_makePublicByNonAdmin_is403() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        assertStatus(() -> service.update(mine.getId(), req(null, CollectionVisibility.PUBLIC)), HttpStatus.FORBIDDEN);
    }

    @Test
    void update_anotherAdminsPublicCollection_isAllowed() {
        login(USER);
        role(USER, UserRole.ADMIN);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);

        CollectionDto dto = service.update(pub.getId(), req("Renamed", null));

        assertThat(dto.getName()).isEqualTo("Renamed");
        assertThat(dto.getVisibility()).isEqualTo(CollectionVisibility.PUBLIC);
        verify(collectionRepository).existsByUserIdAndNameIgnoreCaseAndIdNot(OTHER, "Renamed", pub.getId());
        verify(collectionRepository).existsByVisibilityAndNameIgnoreCaseAndIdNot(CollectionVisibility.PUBLIC, "Renamed", pub.getId());
    }

    @Test
    void update_renameOwnPrivate_andNullNameKeepsIt() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);

        assertThat(service.update(mine.getId(), req(" Mới  tên ", null)).getName()).isEqualTo("Mới tên");
        assertThat(service.update(mine.getId(), req(null, null)).getName()).isEqualTo("Mới tên");
        verify(collectionRepository, never()).lockOwner(anyLong());
    }

    @Test
    void update_nameClash_is409() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(collectionRepository.existsByUserIdAndNameIgnoreCaseAndIdNot(USER, "Dup", mine.getId())).thenReturn(true);

        assertStatus(() -> service.update(mine.getId(), req("Dup", null)), HttpStatus.CONFLICT);
        assertThat(mine.getName()).isEqualTo("C-" + USER);
    }

    @Test
    void update_makingAnotherAdminsPublicCollectionPrivate_transfersItToTheActor() {
        login(USER);
        role(USER, UserRole.ADMIN);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);

        CollectionDto dto = service.update(pub.getId(), req(null, CollectionVisibility.PRIVATE));

        assertThat(dto.getVisibility()).isEqualTo(CollectionVisibility.PRIVATE);
        assertThat(pub.getUserId()).isEqualTo(USER);
        verify(collectionRepository).lockOwner(USER);
        verify(collectionRepository).existsByUserIdAndNameIgnoreCaseAndIdNot(USER, pub.getName(), pub.getId());
    }

    @Test
    void update_takeOver_respectsTheActorsCollectionCap() {
        login(USER);
        role(USER, UserRole.ADMIN);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(collectionRepository.countByUserId(USER)).thenReturn((long) VideoCollectionServiceImpl.MAX_COLLECTIONS_PER_USER);

        assertStatus(() -> service.update(pub.getId(), req(null, CollectionVisibility.PRIVATE)), HttpStatus.CONFLICT);
        assertThat(pub.getUserId()).isEqualTo(OTHER);
    }

    @Test
    void update_ownPublicToPrivate_keepsTheOwner() {
        login(USER);
        role(USER, UserRole.ADMIN);
        VideoCollection pub = stored(USER, CollectionVisibility.PUBLIC, false);

        service.update(pub.getId(), req(null, CollectionVisibility.PRIVATE));

        assertThat(pub.getUserId()).isEqualTo(USER);
        verify(collectionRepository, never()).lockOwner(anyLong());
    }

    @Test
    void publicCollection_isNotManageableByNonAdmins_evenItsDemotedOwner() {
        login(USER);
        VideoCollection pub = stored(USER, CollectionVisibility.PUBLIC, false);
        assertStatus(() -> service.delete(pub.getId()), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.addVideo(pub.getId(), 5L), HttpStatus.NOT_FOUND);
    }

    @Test
    void delete_ownPrivate() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        service.delete(mine.getId());
        verify(collectionRepository).delete(mine);
    }

    // ---- items ----

    @Test
    void addVideo_hiddenVideo_is404() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(videoSourceRepository.existsByIdAndVisibilityNotAndStatus(5L, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)).thenReturn(false);

        assertStatus(() -> service.addVideo(mine.getId(), 5L), HttpStatus.NOT_FOUND);
        verify(itemRepository, never()).addItem(any(), any());
    }

    @Test
    void addVideo_nullVideo_is404() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        assertStatus(() -> service.addVideo(mine.getId(), null), HttpStatus.NOT_FOUND);
    }

    @Test
    void addVideo_full_is409() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(videoSourceRepository.existsByIdAndVisibilityNotAndStatus(5L, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)).thenReturn(true);
        when(itemRepository.countItems(mine.getId())).thenReturn((long) VideoCollectionServiceImpl.MAX_ITEMS_PER_COLLECTION);

        assertStatus(() -> service.addVideo(mine.getId(), 5L), HttpStatus.CONFLICT);
    }

    @Test
    void addVideo_idempotent_touchesOnlyWhenInserted() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(videoSourceRepository.existsByIdAndVisibilityNotAndStatus(5L, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)).thenReturn(true);
        when(itemRepository.addItem(mine.getId(), 5L)).thenReturn(1, 0);

        assertThat(service.addVideo(mine.getId(), 5L)).isTrue();
        assertThat(service.addVideo(mine.getId(), 5L)).isFalse();

        verify(collectionRepository).save(mine); // once: the second add was a no-op
        assertThat(mine.getUpdatedAt()).isNotNull();
    }

    @Test
    void removeVideo_missingItem_isNoop() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.removeItem(mine.getId(), 5L)).thenReturn(0);

        service.removeVideo(mine.getId(), 5L);

        verify(collectionRepository, never()).save(any());
    }

    private void moveAndExpect(VideoCollection c, Long videoId, Long after, Long... expected) {
        service.moveVideo(c.getId(), videoId, after);
        verify(itemRepository).renumber(c.getId(), expected);
    }

    @Test
    void moveVideo_toTop_middle_andBottom() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findOrderedVideoIds(mine.getId())).thenReturn(List.of(1L, 2L, 3L, 4L));

        moveAndExpect(mine, 3L, null, 3L, 1L, 2L, 4L);
        org.mockito.Mockito.clearInvocations(itemRepository);
        moveAndExpect(mine, 1L, 3L, 2L, 3L, 1L, 4L);
        org.mockito.Mockito.clearInvocations(itemRepository);
        moveAndExpect(mine, 1L, 4L, 2L, 3L, 4L, 1L);
        verify(collectionRepository, never()).save(any());
    }

    @Test
    void moveVideo_alreadyInPlace_isNoop() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findOrderedVideoIds(mine.getId())).thenReturn(List.of(1L, 2L, 3L));

        service.moveVideo(mine.getId(), 1L, null);
        service.moveVideo(mine.getId(), 2L, 1L);

        verify(itemRepository, never()).renumber(any(), any());
    }

    @Test
    void moveVideo_unknownVideoOrAnchor_is404() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findOrderedVideoIds(mine.getId())).thenReturn(List.of(1L, 2L));

        assertStatus(() -> service.moveVideo(mine.getId(), 9L, null), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.moveVideo(mine.getId(), 1L, 9L), HttpStatus.NOT_FOUND);
        verify(itemRepository, never()).renumber(any(), any());
    }

    @Test
    void moveVideo_afterItself_is400() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);

        assertStatus(() -> service.moveVideo(mine.getId(), 1L, 1L), HttpStatus.BAD_REQUEST);
        verify(itemRepository, never()).renumber(any(), any());
    }

    @Test
    void moveVideo_notManageable_is404() {
        login(USER);
        VideoCollection theirs = stored(OTHER, CollectionVisibility.PRIVATE, false);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);

        assertStatus(() -> service.moveVideo(theirs.getId(), 1L, null), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.moveVideo(pub.getId(), 1L, null), HttpStatus.NOT_FOUND);
        verify(itemRepository, never()).renumber(any(), any());
    }

    @Test
    void moveVideo_publicEvictsCache_privateDoesNot_andNeverTouches() {
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC)).thenReturn(List.of());
        service.getPublic();

        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findOrderedVideoIds(mine.getId())).thenReturn(List.of(1L, 2L));
        service.moveVideo(mine.getId(), 2L, null);
        SecurityContextHolder.clearContext();
        service.getPublic();
        verify(collectionRepository, times(1)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);

        login(USER);
        role(USER, UserRole.ADMIN);
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(itemRepository.findOrderedVideoIds(pub.getId())).thenReturn(List.of(1L, 2L));
        service.moveVideo(pub.getId(), 2L, null);
        SecurityContextHolder.clearContext();
        service.getPublic();
        verify(collectionRepository, times(2)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);

        assertThat(mine.getUpdatedAt()).isNull();
        assertThat(pub.getUpdatedAt()).isNull();
        verify(collectionRepository, never()).save(any());
    }

    @Test
    void moveVideo_requiresLogin() {
        assertStatus(() -> service.moveVideo(UUID.randomUUID(), 1L, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void removeVideo_existingItem_touches() {
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.removeItem(mine.getId(), 5L)).thenReturn(1);

        service.removeVideo(mine.getId(), 5L);

        verify(collectionRepository).save(mine);
    }

    @Test
    void membership_returnsContainingCollectionIds() {
        login(USER);
        VideoCollection a = stored(USER, CollectionVisibility.PRIVATE, true);
        VideoCollection b = stored(USER, CollectionVisibility.PRIVATE, false);
        when(collectionRepository.findManageable(USER, false)).thenReturn(List.of(a, b));
        when(itemRepository.findCollectionIdsContaining(5L, List.of(a.getId(), b.getId())))
                .thenReturn(List.of(b.getId().toString()));

        assertThat(service.getMembership(5L)).containsExactly(b.getId());
        assertThat(service.getMembership(null)).isEmpty();
    }

    @Test
    void membership_noManageableCollections_isEmpty() {
        login(USER);
        when(collectionRepository.findManageable(USER, false)).thenReturn(List.of());

        assertThat(service.getMembership(5L)).isEmpty();
        verify(itemRepository, never()).findCollectionIdsContaining(anyLong(), anyCollection());
    }

    @Test
    void membership_requiresLogin() {
        assertStatus(() -> service.getMembership(5L), HttpStatus.UNAUTHORIZED);
    }

    // ---- projections ----

    private static VideoCollectionItemRepository.ItemCounts counts(UUID id, long visible, long unavailable) {
        return new VideoCollectionItemRepository.ItemCounts() {
            public String getCollectionId() { return id.toString(); }
            public Long getVisibleCount() { return visible; }
            public Long getUnavailableCount() { return unavailable; }
        };
    }

    private static VideoCollectionItemRepository.Cover cover(UUID id, Long videoId, String fileId) {
        return new VideoCollectionItemRepository.Cover() {
            public String getCollectionId() { return id.toString(); }
            public Long getVideoId() { return videoId; }
            public String getFileId() { return fileId; }
        };
    }

    // ── library cache (CollectionCache) ─────────────────────────────────────────

    private VideoCollection publicWithVideo() {
        VideoCollection pub = stored(OTHER, CollectionVisibility.PUBLIC, false);
        VideoSource v = VideoSource.builder().id(5L).sourceId("f5").title("t").status(VideoStatus.PUBLISHED).build();
        when(itemRepository.findVisibleVideos(eq(pub.getId()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(v), PageRequest.of(0, 10), 1));
        return pub;
    }

    @Test
    void getPublic_guest_secondCallIsServedFromCache_withoutTransaction() {
        VideoCollection full = stored(OTHER, CollectionVisibility.PUBLIC, false);
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC)).thenReturn(List.of(full));
        when(itemRepository.countByCollection(anyCollection())).thenReturn(List.of(counts(full.getId(), 3, 0)));

        assertThat(service.getPublic()).hasSize(1);
        assertThat(service.getPublic()).hasSize(1);

        verify(collectionRepository, times(1)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);
        verify(transactionManager, times(1)).getTransaction(any()); // only the miss opened a transaction
    }

    @Test
    void getPublic_admin_bypassesCache() {
        login(USER);
        role(USER, UserRole.SUPER_ADMIN);
        when(collectionRepository.findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC)).thenReturn(List.of());

        service.getPublic();
        service.getPublic();

        verify(collectionRepository, times(2)).findTop100ByVisibilityOrderByUpdatedAtDesc(CollectionVisibility.PUBLIC);
    }

    @Test
    void getVideos_publicCollection_isCached_privateIsNot() {
        VideoCollection pub = publicWithVideo();
        login(USER);
        VideoCollection mine = stored(USER, CollectionVisibility.PRIVATE, false);
        when(itemRepository.findVisibleVideos(eq(mine.getId()), any(Pageable.class))).thenReturn(Page.empty());

        service.getVideos(pub.getId(), 0, 10);
        assertThat(service.getVideos(pub.getId(), 0, 10).getContent()).singleElement()
                .extracting(VideoDto::getFileId).isEqualTo("f5");
        service.getVideos(mine.getId(), 0, 10);
        service.getVideos(mine.getId(), 0, 10);

        verify(collectionRepository, times(1)).findById(pub.getId());
        verify(collectionRepository, times(2)).findById(mine.getId());
    }

    @Test
    void getVideos_cacheKeyIncludesPageAndHlsFlag() {
        VideoCollection pub = publicWithVideo();

        service.getVideos(pub.getId(), 0, 10);
        service.getVideos(pub.getId(), 1, 10);
        when(hlsPlaybackService.hlsEnabled()).thenReturn(true);
        service.getVideos(pub.getId(), 0, 10);

        verify(collectionRepository, times(3)).findById(pub.getId());
    }

    @Test
    void catalogChange_viaFeedCache_clearsLibraryCaches() {
        VideoCollection pub = publicWithVideo();

        service.getVideos(pub.getId(), 0, 10);
        feedCache.invalidate(); // e.g. admin hides a video
        service.getVideos(pub.getId(), 0, 10);

        verify(collectionRepository, times(2)).findById(pub.getId());
    }

    @Test
    void addVideoToPublicCollection_evictsLibraryCaches() {
        VideoCollection pub = publicWithVideo();
        login(USER);
        role(USER, UserRole.ADMIN);
        when(videoSourceRepository.existsByIdAndVisibilityNotAndStatus(6L, VideoVisibility.HIDDEN, VideoStatus.PUBLISHED)).thenReturn(true);
        when(itemRepository.addItem(pub.getId(), 6L)).thenReturn(1);

        service.getVideos(pub.getId(), 0, 10);
        service.addVideo(pub.getId(), 6L);
        service.getVideos(pub.getId(), 0, 10);

        verify(collectionCache).invalidateAll();
        verify(collectionRepository, times(2)).findById(pub.getId());
    }
}

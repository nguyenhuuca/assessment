package com.canhlabs.funnyapp.service.impl;

import com.canhlabs.funnyapp.cache.DriveFileLocks;
import com.canhlabs.funnyapp.cache.FeedCache;
import com.canhlabs.funnyapp.cache.StatsCache;
import com.canhlabs.funnyapp.entity.VideoSource;
import com.canhlabs.funnyapp.entity.VideoImportJob;
import com.canhlabs.funnyapp.enums.VideoVisibility;
import com.canhlabs.funnyapp.repo.VideoImportJobRepository;
import com.canhlabs.funnyapp.event.VideoIngestedEvent;
import com.canhlabs.funnyapp.repo.VideoSourceRepository;
import com.canhlabs.funnyapp.service.ChatGptService;
import com.canhlabs.funnyapp.service.DriveVideoDownloader;
import com.canhlabs.funnyapp.service.VideoAccessService;
import com.canhlabs.funnyapp.service.VideoStorageService;
import com.canhlabs.funnyapp.utils.AppConstant;
import com.canhlabs.funnyapp.utils.LimitedInputStream;
import com.canhlabs.funnyapp.utils.Contract;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.model.FileList;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;


@Slf4j
@Service
public class VideoStorageServiceImpl implements VideoStorageService {

    public static final String EXTENSION = ".full";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-]+");
    private StatsCache statsCache;
    private VideoAccessService videoAccessService;
    private DriveVideoDownloader driveVideoDownloader;
    private DriveFileLocks driveFileLocks;
    private Drive drive;
    private VideoSourceRepository videoSourceRepository;
    private ChatGptService chatGptService;
    private ApplicationEventPublisher eventPublisher;
    private FeedCache feedCache;
    private VideoImportJobRepository videoImportJobRepository;

    @Autowired
    public void injectVideoImportJobRepository(VideoImportJobRepository videoImportJobRepository) {
        this.videoImportJobRepository = videoImportJobRepository;
    }

    @Autowired
    public void injectFeedCache(FeedCache feedCache) {
        this.feedCache = feedCache;
    }

    @Autowired
    public void injectEventPublisher(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    @Autowired
    public void injectChatGptService(ChatGptService chatGptService) {
        this.chatGptService = chatGptService;
    }

    @Autowired
    public void injectVideoSourceRepository(VideoSourceRepository videoSourceRepository) {
        this.videoSourceRepository = videoSourceRepository;
    }

    @Autowired
    public void injectDrive(Drive drive) {
        this.drive = drive;
    }

    @Autowired
    public void injectDriveVideoDownloader(DriveVideoDownloader driveVideoDownloader) {
        this.driveVideoDownloader = driveVideoDownloader;
    }

    @Autowired
    public void injectDriveFileLocks(DriveFileLocks driveFileLocks) {
        this.driveFileLocks = driveFileLocks;
    }


    @Autowired
    public void injectVideoAccessService(VideoAccessService videoAccessService) {
        this.videoAccessService = videoAccessService;
    }

    @Autowired
    public void injectCacheStatsService(StatsCache statsCache) {
        this.statsCache = statsCache;
    }


    @WithSpan
    @Override
    public InputStream getFileRangeFromDisk(String fileId, long start, long end) throws IOException {
        File file = new File(AppConstant.CACHE_DIR, fileId + EXTENSION);
        if (!file.exists()) {
            throw new FileNotFoundException("Full file not found: " + file.getAbsolutePath());
        }
        statsCache.recordMiss(fileId);
        videoAccessService.recordAccess(fileId);
        long length = end - start + 1;
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            raf.seek(start);
            return new LimitedInputStream(new FileInputStream(raf.getFD()), length, raf);
        } catch (IOException | RuntimeException e) {
            raf.close(); // nothing owns the file yet, so close it here
            throw e;
        }
    }

    @WithSpan
    @Override
    public long getFileSizeFromDisk(String fileId) throws IOException {
        File file = new File(AppConstant.CACHE_DIR, fileId + EXTENSION);
        if (!file.exists()) {
            throw new FileNotFoundException("Full file not found: " + file.getAbsolutePath());
        }
        return file.length();
    }

    @WithSpan
    public void downloadFileFromFolder(String folderId, String uploadedAfter) throws IOException {
        List<com.google.api.services.drive.model.File> files = listFilesInFolder(folderId, uploadedAfter);
        if (files.isEmpty()) {
            log.info("No new files found in folder {}", folderId);
            return;
        }

        // One platform thread per file (blocking Drive I/O), as before; close() waits for every download
        try (var executor = Executors.newThreadPerTaskExecutor(Thread.ofPlatform().name("download-", 0).factory())) {
            List<Future<?>> downloads = new ArrayList<>(files.size());
            for (com.google.api.services.drive.model.File file : files) {
                downloads.add(executor.submit(() -> {
                    java.io.File localFile = new java.io.File(AppConstant.CACHE_DIR, file.getId().concat(EXTENSION));
                    if (localFile.exists()) {
                        log.info("File already exists: {}, skipping", file.getName());
                        return null;
                    }
                    if (!driveFileLocks.tryClaim(file.getId())) {
                        log.info("File {} is being synced by an admin force sync, skipping", file.getName());
                        return null;
                    }
                    try {
                        log.info("Downloading {} ({} bytes)", file.getName(), file.getSize());
                        String thumbnailUrl = driveVideoDownloader.download(file.getId(), file.getSize(), bytes -> { });
                        log.info("Downloaded file {} completely", file.getName());
                        saveInfo(file.getId(), DriveVideoDownloader.titleOf(file.getName()), thumbnailUrl);
                    } finally {
                        driveFileLocks.release(file.getId());
                    }
                    return null;
                }));
            }
            awaitDownloads(downloads, folderId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // keep the interrupt visible to the caller (e.g. scheduler shutdown)
            log.error("Error downloading files from folder {}: {}", folderId, e.getMessage());
            throw new RuntimeException(e);
        }

    }

    /**
     * Waits for every download. A failed download is logged and does not stop the others (same as the old
     * structured scope, which ignored subtask failures); an interrupt cancels the remaining downloads.
     */
    private static void awaitDownloads(List<Future<?>> downloads, String folderId) throws InterruptedException {
        try {
            for (Future<?> download : downloads) {
                try {
                    download.get();
                } catch (ExecutionException e) {
                    log.error("Download from folder {} failed: {}", folderId, String.valueOf(e.getCause()));
                }
            }
        } catch (InterruptedException e) {
            downloads.forEach(d -> d.cancel(true));
            throw e;
        }
    }

    @WithSpan
    @Override
    public void deleteIfEligible(String fileId) {
        requireSafeId(fileId);
        Path cacheDir = Paths.get(AppConstant.CACHE_DIR).toAbsolutePath().normalize();
        Path filePath = cacheDir.resolve(fileId.concat(EXTENSION)).normalize();
        Contract.require(filePath.startsWith(cacheDir), "File is outside the cache directory");
        if (!driveFileLocks.tryClaim(fileId)) {
            throw new IllegalStateException("File " + fileId + " is being synced, try again later");
        }
        try {
            Files.deleteIfExists(filePath);
        } catch (IOException e) {
            log.error("Failed to delete file {}: {}", filePath, e.getMessage(), e);
            throw new IllegalStateException("Could not delete local file " + fileId, e);
        } finally {
            driveFileLocks.release(fileId);
        }
    }

    @WithSpan
    @Override
    public void deleteDriveFile(String fileId) {
        requireSafeId(fileId);
        try {
            drive.files().delete(fileId).execute();
        } catch (GoogleJsonResponseException e) {
            if (e.getStatusCode() == 404) {
                log.info("Drive file {} is already gone", fileId);
                return;
            }
            throw new IllegalStateException("Could not delete Drive file " + fileId
                    + " (HTTP " + e.getStatusCode() + ")", e);
        } catch (IOException e) {
            throw new IllegalStateException("Could not delete Drive file " + fileId, e);
        }
    }

    private static void requireSafeId(String fileId) {
        Contract.require(fileId != null && SAFE_ID.matcher(fileId).matches(), "Invalid file id");
    }

    @WithSpan
    List<com.google.api.services.drive.model.File> listFilesInFolder(String folderId, String uploadedAfter) throws IOException {
        String query = String.format("'%s' in parents and trashed = false and createdTime >= '%s'", folderId, uploadedAfter);
        return drive.files().list()
                .setQ(query)
                .setFields("files(id, name, size, createdTime)")
                .execute()
                .getFiles();
    }

    @WithSpan
    List<com.google.api.services.drive.model.File> listFilesInFolder(Drive drive, String folderId) throws IOException {
        Instant fifteenMinutesAgo = Instant.now().minus(Duration.ofMinutes(15));
        String isoTime = DateTimeFormatter.ISO_INSTANT.format(fifteenMinutesAgo);

        String query = String.format("'%s' in parents and trashed = false and createdTime > '%s'", folderId, isoTime);
        log.info("Querying files in folder {}: {}", folderId, query);
        List<com.google.api.services.drive.model.File> files = new ArrayList<>();
        Drive.Files.List request = drive.files().list()
                .setQ(query)
                .setFields("nextPageToken, files(id, name, createdTime)");
        do {
            FileList fileList = request.execute();
            files.addAll(fileList.getFiles());
            request.setPageToken(fileList.getNextPageToken());
        } while (request.getPageToken() != null && !request.getPageToken().isEmpty());
        log.info("Found {} files in folder {}", files.size(), folderId);
        return files;
    }

    @WithSpan
    void saveInfo(String fileId, String title, String thumbnailPath) {
        if (videoSourceRepository.existsBySourceId(fileId)) {
            log.info("Video source already exists for Drive file {}, skipping save", fileId);
            return;
        }
        log.info("Saving video source for Drive file {} (title: {})", fileId, title);
        String desc = makeDesc(title);
        VideoSource entity = VideoSource.builder()
                .videoId(System.nanoTime())
                .sourceType("google_drive")
                .sourceId(fileId)
                .title(title)
                .desc(desc)
                .credentialsRef("")
                .thumbnailPath(thumbnailPath)
                .visibility(visibilityFor(fileId))
                .fileSize(cachedFileSize(fileId))
                .build();
        log.info("Video source to save: videoId={}, sourceType={}, sourceId={}, title={}, desc={}, thumbnailPath={}, status={}, priority={}, visibility={}",
                entity.getVideoId(), entity.getSourceType(), entity.getSourceId(), entity.getTitle(), entity.getDesc(),
                entity.getThumbnailPath(), entity.getStatus(), entity.getPriority(), entity.getVisibility());
        videoSourceRepository.save(entity);
        feedCache.invalidate();
        log.info("Saved video source id={} videoId={} for Drive file {}", entity.getId(), entity.getVideoId(), fileId);
        publishIngested(fileId, entity.getId());
    }

    /** Size of CACHE_DIR/<fileId>.full, or null when it is missing or unreadable; never throws. */
    private Long cachedFileSize(String fileId) {
        try {
            return getFileSizeFromDisk(fileId);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Publish-only: a failing listener or publisher must never fail or change the ingest. */
    private void publishIngested(String fileId, Long videoSourceId) {
        try {
            eventPublisher.publishEvent(new VideoIngestedEvent(fileId, videoSourceId));
        } catch (RuntimeException e) {
            log.warn("Could not publish VideoIngestedEvent for Drive file {}: {}", fileId, e.getMessage());
        }
    }

    @WithSpan
    @Override
    public void upsertInfo(String fileId, String title, String thumbnailPath) {
        // poem only for a new row or one still without description; the upsert keeps an existing one
        boolean hasDesc = videoSourceRepository.findBySourceId(fileId)
                .map(VideoSource::getDesc)
                .filter(d -> !d.isBlank())
                .isPresent();
        String desc = hasDesc ? null : makeDesc(title);
        videoSourceRepository.upsertDriveSource(System.nanoTime(), fileId, title, desc, thumbnailPath,
                visibilityFor(fileId).name(), cachedFileSize(fileId));
        feedCache.invalidate();
        log.info("Upserted video source for Drive file {} (title: {})", fileId, title);
    }

    /** Visibility chosen at import time (latest job for the Drive file), FEED when no job exists (Rule 6). */
    private VideoVisibility visibilityFor(String fileId) {
        return videoImportJobRepository.findFirstByDriveFileIdOrderByIdDesc(fileId)
                .map(VideoImportJob::getVisibility)
                .orElse(VideoVisibility.FEED);
    }

    /** The poem is optional: an OpenAI failure (e.g. 429 out of credits) must not stop the video from being saved. */
    private String makeDesc(String title) {
        // Poem descriptions turned off (owner, 2026-12-13): new videos are saved without a description.
        // Uncomment to generate a poem on ingest again.
        // try {
        //     return chatGptService.makePoem(title);
        // } catch (RuntimeException e) {
        //     log.warn("ChatGPT poem failed for '{}', saving without description: {}", title, e.getMessage());
        //     return null;
        // }
        return null;
    }
}
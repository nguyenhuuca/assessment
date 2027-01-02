package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.streaming.StreamChunkResult;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.google.api.services.drive.Drive;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

public interface StreamVideoService {


    /**
     * Retrieves a file from storage using Random Access File (RAF) for partial reads.
     *
     * @param fileId The ID of the file to retrieve.
     * @param start  The starting byte position.
     * @param end    The ending byte position.
     * @return A StreamChunkResult containing the file content and metadata.
     * @throws IOException If an error occurs while accessing the file.
     */
    StreamChunkResult getPartialFileUsingRAF(String fileId, long start, long end) throws IOException;

    /**
     * Gets the size of a file in bytes.
     *
     * @param fileId The ID of the file to check.
     * @return The size of the file in bytes.
     * @throws IOException If an error occurs while accessing the file.
     */
    long getFileSize(String fileId) throws IOException;


    /**
     * Retrieves a list of videos available for streaming.
     *
     * @return A list of VideoDto objects representing the videos.
     */
    List<VideoDto> getVideosToStream();

    /**
     * Retrieves a video by its ID.
     *
     * @param id The ID of the video to retrieve.
     * @return A VideoDto object representing the video.
     */
    VideoDto getVideoById(Long id);

    /**
     * A video anyone may open by link: published and not hidden. Hidden, unpublished and missing videos are all
     * empty, so callers cannot tell them apart (deep links, link previews).
     *
     * @param id the video id
     * @return the video, or empty
     */
    Optional<VideoDto> findPublicVideo(Long id);

    /**
     * Retrieves a video by its source ID.
     *
     * @param sourceId The source ID of the video to retrieve.
     * @return A VideoDto object representing the video.
     */
    VideoDto getVideoBySourceId(String sourceId);


    void updateDesc();


}

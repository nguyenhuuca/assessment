package com.canhlabs.funnyapp.service.video;

public interface VideoViewService {

    /**
     * Counts one view of the video for this viewer, at most once per dedup window.
     *
     * @param viewerKey "USER:&lt;email&gt;" or "IP:&lt;client ip&gt;"
     * @return true when the view was accepted; it is written to the database within one flush interval
     *         ({@code ViewCountBuffer}), and ignored there if the video is unknown or hidden
     */
    boolean recordView(Long videoId, String viewerKey);
}

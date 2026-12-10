package com.canhlabs.funnyapp.web;

import com.canhlabs.funnyapp.aop.AuditLog;
import com.canhlabs.funnyapp.aop.HasPermission;
import com.canhlabs.funnyapp.aop.RateLimited;
import com.canhlabs.funnyapp.dto.webapi.ResultObjectInfo;
import com.canhlabs.funnyapp.enums.Permission;
import com.canhlabs.funnyapp.enums.ResultStatus;
import com.canhlabs.funnyapp.service.aichat.VideoEmbeddingService;
import com.canhlabs.funnyapp.service.aichat.help.HelpDocsService;
import com.canhlabs.funnyapp.utils.AppConstant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Admin re-index of the AI Video Chat embeddings (FR-6). */
@RestController
@RequestMapping(AppConstant.API.BASE_URL + "/admin/ai-chat")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAiChatController {

    /** Body of the re-index call; a null {@code videoId} re-indexes every video. */
    public record ReindexRequest(Long videoId) {
    }

    private VideoEmbeddingService embeddingService;

    @Autowired
    public void injectEmbeddingService(VideoEmbeddingService embeddingService) {
        this.embeddingService = embeddingService;
    }

    private HelpDocsService helpDocsService;

    @Autowired
    public void injectHelpDocsService(HelpDocsService helpDocsService) {
        this.helpDocsService = helpDocsService;
    }

    @PostMapping("/reindex")
    @HasPermission(perm = Permission.ADMIN)
    @AuditLog("AI chat reindex")
    @RateLimited(permit = 5)
    public ResponseEntity<ResultObjectInfo<Map<String, Integer>>> reindex(@RequestBody(required = false) ReindexRequest request) {
        Long videoId = request == null ? null : request.videoId();
        int queued = embeddingService.reindex(videoId);
        if (videoId == null) {
            helpDocsService.reindexAll();
        }
        ResultObjectInfo<Map<String, Integer>> body = ResultObjectInfo.<Map<String, Integer>>builder()
                .status(ResultStatus.SUCCESS).data(Map.of("queued", queued)).build();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }
}

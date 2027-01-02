package com.canhlabs.funnyapp.service.video;

import com.canhlabs.funnyapp.service.support.Converter;
import com.canhlabs.funnyapp.entity.ShareLink;
import com.canhlabs.funnyapp.entity.User;
import com.canhlabs.funnyapp.repo.ShareLinkRepo;
import com.canhlabs.funnyapp.repo.UserRepo;
import com.canhlabs.funnyapp.config.AppProperties;
import com.canhlabs.funnyapp.utils.AppUtils;
import com.canhlabs.funnyapp.dto.video.ShareRequestDto;
import com.canhlabs.funnyapp.dto.user.UserDetailDto;
import com.canhlabs.funnyapp.dto.video.VideoDto;
import com.canhlabs.funnyapp.exception.CustomException;
import com.canhlabs.funnyapp.config.JsonMappers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@Slf4j
public class ShareServiceImpl implements ShareService {
    private static final String API_GOOGLE = "https://www.googleapis.com/youtube/v3/videos?";

    private AppProperties props;
    private ShareLinkRepo shareLinkRepo;
    private UserRepo userRepo;
    private RestTemplate restTemplate;

    @Autowired
    public  void injectRestTemplate(RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }
    @Autowired
    public void injectShareLink(ShareLinkRepo shareLinkRepo){
        this.shareLinkRepo = shareLinkRepo;

    }

    @Autowired
    public  void injectUser(UserRepo userRepo) {
        this.userRepo = userRepo;
    }


    @Autowired
    public void injectProp(AppProperties props){
        this.props = props;
    }
    @Override
    public VideoDto shareLink(ShareRequestDto shareRequestDto) {
        VideoDto videoDto = null;
        if(isGoogleDriveUrl(shareRequestDto.getUrl())) {
           videoDto = VideoDto.builder()
                    .title(shareRequestDto.getTitle())
                    .desc(shareRequestDto.getDescription())
                    .embedLink(shareRequestDto.getUrl())
                    .urlLink(shareRequestDto.getUrl())
                    .build();
        } else {
            videoDto =  getInfoFromYoutube(shareRequestDto.getUrl());
        }

        if (videoDto == null) {
            CustomException.raiseKey("error.video.infoUnavailable");
        }

        ShareLink shareLink = toEntity(videoDto);
        shareLink = shareLinkRepo.save(shareLink);
        videoDto.setId(shareLink.getId());
        videoDto.setUserShared(shareLink.getUser().getUserName());
        return videoDto;
    }

    @Override
    public List<VideoDto> getALLShare() {
        UserDetailDto userDetail = AppUtils.getCurrentUser();
        if (userDetail == null) {
            CustomException.raiseKey("error.user.notFound");
        }

        User  user = userRepo.findAllByUserName(userDetail.getEmail());
        List<ShareLink> shareLinks = shareLinkRepo.findAllByUser(user);

        return Converter.videoDtoList(shareLinks);
    }

    @Override
    public List<VideoDto> getShareByUser(String userName) {
        User user = userRepo.findAllByUserName(userName);
        List<ShareLink> shareLinks = shareLinkRepo.findAllByUser(user);
        return Converter.videoDtoList(shareLinks);
    }

    @Override
    public String deleteShareLink(Long videoId) {
        UserDetailDto current = AppUtils.getCurrentUser();
        if (current == null || current.getId() == null) {
            throw CustomException.of(HttpStatus.UNAUTHORIZED, 401, "error.auth.required");
        }
        // owner only (CWE-639); a foreign id gets the same 404 as a missing one, so ids cannot be probed
        ShareLink link = shareLinkRepo.findById(videoId)
                .filter(l -> l.getUser() != null && Objects.equals(l.getUser().getId(), current.getId()))
                .orElseThrow(() -> CustomException.of(HttpStatus.NOT_FOUND, 404, "error.share.notFound"));
        shareLinkRepo.delete(link);
        return "success";
    }

    /**
     * Using to parse url post from user and get video info from youtube
     * @param link post by user
     * @return video info
     */
    VideoDto getInfoFromYoutube(String link) {
        VideoDto videoDto = null;
        try {
            URL url = new URL(link);
            Map<String, String> map = getQueryParam(url.getQuery());
            String videoId = map.get("v");
            videoDto = requestYouTube(link,videoId);
            log.info(videoId);
        } catch (Exception ex) {
            log.error("Error get video info from youtube", ex);
            CustomException.raiseKey("error.video.infoUnavailable");
        }
        return videoDto;
    }

    /**
     * Using RestTemplate to mask rest api to googleapi with api key
     * @param link url post by user
     * @param videoId detect from link
     * @return video info
     */
    VideoDto requestYouTube(String link, String videoId) {
        String url = API_GOOGLE +
                "id=" + videoId + "&" +
                "key=" + props.getGoogleApiKey() + "&" +
                "part=" + props.getGooglePart();

        // make an HTTP GET request
        String json = restTemplate.getForObject(url, String.class);
        JsonMapper mapper = JsonMappers.create();
        JsonNode jsonNode = mapper.readTree(json);
        JsonNode snippet = jsonNode.get("items").get(0).get("snippet");
        String title = snippet.get("title").asText();
        String desc = snippet.get("description").asText();
        log.info(json);

        return VideoDto.builder()
                .title(title)
                .urlLink(link)
                .desc(desc)
                .embedLink("https://youtube.com/embed/".concat(videoId))
                .build();
    }

    /**
     * Map to hold key and value of query param
     * @param query theo query string follow fromat: a1=v1&=a2=v2....
     * @return hashmap
     */
    private Map<String, String> getQueryParam(String query) {
        String[] params = query.split("&");
        Map<String, String> map = new HashMap<>();
        for (String param : params) {
            try {
                String name = param.split("=")[0];
                String value = param.split("=")[1];
                map.put(name, value);
            } catch (Exception ex) {
                log.error(ex.getMessage());
            }

        }
        return map;
    }

    private ShareLink toEntity(VideoDto videoDto) {
        UserDetailDto currentUser = AppUtils.getCurrentUser();
        if(currentUser == null) {
            throw  CustomException.builder().message("Error get current user").build();
        }
        return ShareLink.builder()
                .title(videoDto.getTitle())
                .desc(videoDto.getDesc())
                .embedLink(videoDto.getEmbedLink())
                .urlLink(videoDto.getUrlLink())
                .user(userRepo.findAllById(currentUser.getId()))
                .build();
    }
    private boolean isGoogleDriveUrl(String url) {
        return url != null && (url.contains("drive.google.com") || url.contains("docs.google.com/file/d/"));
    }
}

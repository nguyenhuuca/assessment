# Link-preview crawlers of /v/{id} get Open Graph HTML from the app (ADR-0047)
map $http_user_agent $link_preview_bot {
    default 0;
    "~*(facebookexternalhit|facebookcatalog|meta-externalagent|Zalo|Twitterbot|TelegramBot|Discordbot|Slackbot|LinkedInBot|WhatsApp|Pinterest|SkypeUriPreview|redditbot|Embedly)" 1;
}

# Load shedding for the API (2026-12-06, plan-cold-start-warmup): at most 200 API requests in flight to the app,
# the rest get 503 from nginx at once. Long-lived streams (video Range, SSE) have an empty key, so they are not counted.
map $uri $api_conc_key {
    default                                    "api";
    "~^/api/v1/funny-app/video-stream/stream/" "";
    "~^/api/v1/funny-app/notifications/stream" "";
    "~^/api/v1/funny-app/ai-chat/messages"     "";
}
limit_conn_zone $api_conc_key zone=api_conc:1m;

# ADR-0042: CORS origins for nginx-served HLS segments (same as Spring WebSecurityConfig)
map $http_origin $hls_cors_origin {
    default "";
    "~^https://([a-z0-9-]+\.)?canh-labs\.com$" $http_origin;
    "~^http://localhost(:[0-9]+)?$"             $http_origin;
}

server {
            
        root /var/www/canh-labs.com/html;
        index index.html index.htm index.nginx-debian.html;
        server_name *.canh-labs.com;
        include /etc/nginx/blacklist_ie.conf;


        listen 443 ssl; # managed by Certbot
        listen [::]:443 ssl ipv6only=on; # managed by Certbot
        # ssl_certificate /etc/letsencrypt/live/canh-labs.com/fullchain.pem; # managed by Certbot
        # ssl_certificate_key /etc/letsencrypt/live/canh-labs.com/privkey.pem; # managed by Certbot
        ssl_certificate /etc/letsencrypt/live/canh-labs.com-0001/fullchain.pem;
        ssl_certificate_key /etc/letsencrypt/live/canh-labs.com-0001/privkey.pem;

        include /etc/letsencrypt/options-ssl-nginx.conf; # managed by Certbot
        ssl_dhparam /etc/letsencrypt/ssl-dhparams.pem; # managed by Certbot


        
    	error_page 404 /error_404.html;
        location = /error_404.html {
                root /var/www/canh-labs.com/html;
                internal;

        }
        location /error/404 {
                root /var/www;
                index index.html;
                # try_files $uri $uri/ 
        }
        location ~* ^/(wp-login|admin|xmlrpc) {
                return 444;
        }


        # ADR-0042: HLS segments straight from disk; the playlist and bad names still go to Spring
        location ~ "^/api/v1/funny-app/video-stream/hls/([A-Za-z0-9_-]{1,128})/(seg_[0-9]{1,5}\.ts)$" {
             alias /opt/funnyapp/video-cache/hls/$1/$2;
             disable_symlinks on;
             types { }
             default_type video/mp2t;
             add_header Cache-Control "public, max-age=31536000, immutable" always;
             add_header Access-Control-Allow-Origin $hls_cors_origin always;
             add_header Vary Origin always;
        }

        location @api_busy {
             default_type application/json;
             add_header Retry-After 1 always;
             add_header Access-Control-Allow-Origin $hls_cors_origin always;
             add_header Access-Control-Expose-Headers Retry-After always;
             add_header Vary Origin always;
             add_header Cache-Control no-store always;
             return 503 '{"status":"FAILED","error":{"status":"SERVICE_UNAVAILABLE","message":"Server busy, please retry","code":"SERVER_BUSY"}}';
        }

        location /api/ {
             proxy_pass http://127.0.0.1:8081/;
             limit_conn api_conc 200;
             limit_conn_status 503;
             limit_conn_log_level warn;
             # 503 from limit_conn: same JSON as the app (code SERVER_BUSY) + CORS so the webapp can read it
             error_page 503 = @api_busy;
             proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
             proxy_set_header X-Forwarded-Proto $scheme;
             proxy_set_header X-Forwarded-Port $server_port;
             proxy_set_header   X-Real-IP          $remote_addr;

             proxy_http_version 1.1;
             proxy_set_header Range $http_range;
             proxy_set_header If-Range $http_if_range;
             proxy_set_header Accept-Ranges bytes;

            # Giảm delay + tăng tốc stream
             proxy_buffering off;
             proxy_request_buffering off;
             sendfile on;

             # Tăng buffer RAM để truyền mượt
             proxy_buffers 8 1m;
             proxy_busy_buffers_size 2m;

            # WebSocket và upgrade support
             proxy_set_header Upgrade $http_upgrade;
             proxy_set_header Connection 'upgrade';
             proxy_set_header Host $host;
             proxy_cache_bypass $http_upgrade;
           
        }

        location /v3/ {
             proxy_pass http://127.0.0.1:8081/v3/;
             proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
             proxy_set_header X-Forwarded-Proto $scheme;
             proxy_set_header X-Forwarded-Port $server_port;
             proxy_set_header   X-Real-IP          $remote_addr;

             proxy_http_version 1.1;
             proxy_set_header Upgrade $http_upgrade;
             proxy_set_header Connection 'upgrade';
             proxy_set_header Host $host;
             proxy_cache_bypass $http_upgrade;
           
        }

        location /api/actuator/prometheus {
        # Chỉ cho phép từ IP local
        allow 127.0.0.1;
        deny all;
        proxy_pass http://127.0.0.1:8081/actuator/prometheus;
        proxy_set_header Host $host;
        }

        location /api/actuator/metrics {
        # Chỉ cho phép từ IP local
        allow 127.0.0.1;
        deny all;
        proxy_pass  http://127.0.0.1:8081/actuator/metrics;
        proxy_set_header Host $host;
        }
                location /api/actuator/metrics/ {
        # Chỉ cho phép từ IP local
        allow 127.0.0.1;
        deny all;
        proxy_pass  http://127.0.0.1:8081;
        proxy_set_header Host $host;
        }
}
server {
        listen 443 ssl;
        root /var/www/me.canh-labs.com;
        index index.html index.htm index.nginx-debian.html;

        server_name me.canh-labs.com www.me.canh-labs.com;

        location / {
                try_files $uri $uri/ =404;
        }

}

server {
        listen 443 ssl;
        root /var/www/lich.canh-labs.com;
        index index.html index.htm index.nginx-debian.html;

        server_name lich.canh-labs.com www.lich.canh-labs.com;

        location / {
                try_files $uri $uri/ =404;
        }

}

server {
        listen 443 ssl;
        root /var/www/luong.canh-labs.com;
        index index.html index.htm index.nginx-debian.html;

        server_name luong.canh-labs.com www.luong.canh-labs.com;

        location / {
                try_files $uri $uri/ =404;
        }

}

server {
        listen 443 ssl;
        root /var/www/funnyapp.canh-labs.com;
        index index.html index.htm index.nginx-debian.html;

        server_name funnyapp.canh-labs.com www.funnyapp.canh-labs.com;

        # ADR-0047: crawlers of /v/{id} get Open Graph HTML from the app; people get the SPA
        location ~ "^/v/(\d{1,18})/?$" {
                if ($link_preview_bot) {
                        rewrite ^/v/(\d+)/?$ /__link-preview/$1 last;
                }
                try_files /index.html =404;
        }

        location ~ ^/__link-preview/(\d+)$ {
                internal;
                proxy_pass http://127.0.0.1:8081/v1/funny-app/link-preview/v/$1;
                proxy_set_header Host canh-labs.com;
                proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                proxy_set_header X-Forwarded-Proto https;
                proxy_connect_timeout 2s;
                proxy_read_timeout 5s;
                proxy_intercept_errors on;
                error_page 502 503 504 = /index.html;
        }

        location / {
                try_files $uri $uri/ /index.html;
        }

        # missing JS/CSS chunks stay 404, never index.html (ADR-0041)
        location /assets/ {
                try_files $uri =404;
        }

        location /join {
                root /var/www/funnyapp.canh-labs.com;
                index index.html;
                try_files /index.html =404;
        }

}

###
server {
    listen 443 ssl;
    server_name images.canh-labs.com;
    root /opt/data/images/thumbnails;
    index index.html;

    # When user access  "/", show default image
    location = / {
                default_type image/jpeg;
                root /opt/data/images/thumbnails;
                try_files /serve-image-only.png =404;
        }

    location / {
        autoindex off;  # ❌ Không cho duyệt thư mục
        try_files $uri =404;

        # ✅ Header CORS for frontend
        add_header Access-Control-Allow-Origin *;

        # ✅ Header cache 
        add_header Cache-Control "public, max-age=31536000, immutable";

        # ✅ Return content-type
        types {
            image/jpeg jpeg jpg;
            image/png png;
            image/gif gif;
            image/webp webp;
            image/svg+xml svg;
        }
    }
    error_page 404 = /default.jpg;
}
###


server {
        listen 443 ssl;
        root /var/www/me.canh-labs.com;
        index index.html index.htm index.nginx-debian.html;


        server_name monitor.canh-labs.com www.monitor.canh-labs.com;
        add_header Content-Security-Policy "upgrade-insecure-requests;";
        location / {
             proxy_pass http://localhost:8084/;
             proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
             proxy_set_header X-Forwarded-Proto $scheme;
             proxy_set_header X-Forwarded-Port $server_port;

             proxy_http_version 1.1;
             proxy_set_header Upgrade $http_upgrade;
             proxy_set_header Connection 'upgrade';
             proxy_set_header Host $host;
             proxy_cache_bypass $http_upgrade;
           
        }


}


server {
    listen 443 ssl http2;
    server_name trace.canh-labs.com;

    location / {
        proxy_pass https://<GRAFANA_STACK>.grafana.net;

        # Host & Proto
        proxy_set_header Host <GRAFANA_STACK>.grafana.net;
        proxy_set_header X-Forwarded-Host trace.canh-labs.com;
        proxy_set_header X-Forwarded-Proto https;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;

        proxy_ssl_server_name on;

        # ==== OAuth FIX (QUAN TRỌNG NHẤT) ====
        proxy_cookie_domain grafana.net canh-labs.com;
        proxy_cookie_path / /;

        proxy_redirect https://<GRAFANA_STACK>.grafana.net https://trace.canh-labs.com;

        # WebSocket
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
    }
}



###
server {
  listen 80;
  listen [::]:80;
  server_name *.canh-labs.com www.canh-labs.com;
  return 301 https://$host$request_uri;

}



package com.safewatch.server.push;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

/**
 * 푸시 알림 받을 곳 등록·해제. 실제 주소는 /api/push/... (로그인 필요).
 *   GET    /api/push/vapid-public-key   웹 푸시 구독에 쓰는 공개 키
 *   POST   /api/push/subscriptions      등록 (같은 기기면 주인·키만 바뀜) → 204, 처음이면 확인 알림 1개
 *   DELETE /api/push/subscriptions      해제 (로그아웃 때) → 204
 */
@RestController
@RequestMapping("/push")
public class PushController {

    /** 웹: endpoint = 브라우저가 준 푸시 서비스 주소, keys 필수 / 앱: endpoint = ExponentPushToken[...] */
    public record SubscribeRequest(
            @NotBlank @Pattern(regexp = "web|expo", message = "kind 는 web 또는 expo") String kind,
            @NotBlank @Size(max = 2000) String endpoint,
            Keys keys) {
        public record Keys(String p256dh, String auth) {
        }
    }

    public record UnsubscribeRequest(@NotBlank String endpoint) {
    }

    private static final java.util.regex.Pattern EXPO_TOKEN = java.util.regex.Pattern.compile("Expo(nent)?PushToken\\[[A-Za-z0-9_-]+]");

    private final PushSubscriptionRepository subscriptions;
    private final PushService pushService;
    private final WebPush webPush;

    public PushController(PushSubscriptionRepository subscriptions, PushService pushService, WebPush webPush) {
        this.subscriptions = subscriptions;
        this.pushService = pushService;
        this.webPush = webPush;
    }

    @GetMapping("/vapid-public-key")
    public Map<String, String> vapidPublicKey() {
        if (!webPush.enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "웹 푸시가 설정되지 않았습니다");
        }
        return Map.of("publicKey", webPush.publicKey());
    }

    @PostMapping("/subscriptions")
    public ResponseEntity<Void> subscribe(@AuthenticationPrincipal UUID userId,
                                          @Valid @RequestBody SubscribeRequest r) {
        boolean web = "web".equals(r.kind());
        String p256dh = web && r.keys() != null ? r.keys().p256dh() : null;
        String auth = web && r.keys() != null ? r.keys().auth() : null;
        if (web) {
            // 서버가 이 주소로 직접 요청하므로 알려진 푸시 서비스만(SSRF 방지), 키는 실제로 쓸 수 있는 값만
            if (!WebPush.isPushServiceUrl(r.endpoint()) || !validWebKeys(p256dh, auth)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "올바른 웹 푸시 구독 정보가 아닙니다");
            }
        } else if (!EXPO_TOKEN.matcher(r.endpoint()).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "올바른 Expo 푸시 토큰이 아닙니다");
        }

        // 앱은 열 때마다 이 기기를 다시 등록한다(다른 계정으로 로그인했을 수 있어서). 확인 알림은 처음이거나 주인이 바뀔 때만.
        PushSubscription existing = subscriptions.findByEndpoint(r.endpoint()).orElse(null);
        boolean fresh = existing == null || !existing.getUserId().equals(userId);
        PushSubscription sub = existing != null ? existing : new PushSubscription(userId, r.kind(), r.endpoint(), p256dh, auth);
        sub.assignTo(userId, p256dh, auth);
        sub = subscriptions.save(sub);
        if (fresh) {
            pushService.sendWelcome(sub);
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/subscriptions")
    public ResponseEntity<Void> unsubscribe(@AuthenticationPrincipal UUID userId,
                                            @Valid @RequestBody UnsubscribeRequest r) {
        subscriptions.deleteByEndpointAndUserId(r.endpoint(), userId);
        return ResponseEntity.noContent().build();
    }

    private static boolean validWebKeys(String p256dh, String auth) {
        try {
            WebPush.publicKeyOf(Base64.getUrlDecoder().decode(p256dh));
            return Base64.getUrlDecoder().decode(auth).length == 16;
        } catch (IllegalArgumentException | NullPointerException | GeneralSecurityException e) {
            return false;
        }
    }
}

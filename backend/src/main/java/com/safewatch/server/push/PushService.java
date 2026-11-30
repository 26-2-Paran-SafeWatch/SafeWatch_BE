package com.safewatch.server.push;

import com.safewatch.server.device.Device;
import com.safewatch.server.device.DeviceRepository;
import com.safewatch.server.event.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 새 위험 이벤트를 그 장치 주인에게 푸시로 알린다. 받을 곳마다 종류에 맞게 보낸다.
 *   web  → WebPush (브라우저 웹 푸시)
 *   expo → Expo 푸시 서버 → FCM (안드로이드 앱)
 *
 * 전부 @Async — 장치(라즈베리파이)의 업로드 응답을 기다리게 하지 않고, 푸시가 실패해도 업로드는 성공이다.
 * 끝난 등록(브라우저 알림 해제·앱 삭제)은 보내다가 알게 되면 지운다.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private static final URI EXPO_SEND = URI.create("https://exp.host/--/api/v2/push/send");

    /** 알림을 보내는 등급. 낮음은 보내지 않는다 — 운전 중 알림이 너무 잦아진다. */
    private static final Map<String, String> LEVEL = Map.of("high", "위험 높음", "medium", "주의");

    /** 앱(common.js RISK)과 같은 이름. */
    private static final Map<String, String> RISK = Map.of(
            "lane_departure", "차선 걸침",
            "weaving", "사행 운전",
            "swerving", "급격한 횡이동",
            "drifting", "한쪽 쏠림",
            "speed_irregular", "속도 불규칙");

    private final PushSubscriptionRepository subscriptions;
    private final DeviceRepository devices;
    private final WebPush webPush;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public PushService(PushSubscriptionRepository subscriptions, DeviceRepository devices,
                       WebPush webPush, ObjectMapper json) {
        this.subscriptions = subscriptions;
        this.devices = devices;
        this.webPush = webPush;
        this.json = json;
    }

    /** 새로 저장된 이벤트(재전송 아님)일 때 EventController 가 부른다. */
    @Async
    public void notifyNewEvent(Event event) {
        String level = LEVEL.get(event.getRiskLevel());
        Device device = devices.findById(event.getDeviceId()).orElse(null);
        if (level == null || device == null || device.getOwnerUserId() == null) {
            return;   // 낮음이거나, 주인 없는 장치(아직 아무도 등록 안 함)
        }
        String types = event.getRiskTypes().stream().map(t -> RISK.getOrDefault(t, t)).collect(Collectors.joining(" · "));
        send(subscriptions.findByUserId(device.getOwnerUserId()),
                "⚠ " + level + " · " + event.getRiskScore() + "점",
                types + " — " + device.getName(),
                "/?event=" + event.getId());
    }

    /** 방금 등록한 기기 하나에만 — 알림이 실제로 오는지 바로 확인시켜 준다. */
    @Async
    public void sendWelcome(PushSubscription sub) {
        send(List.of(sub), "SafeWatch 알림이 켜졌습니다", "내 장치가 위험 운전을 감지하면 여기로 알려드립니다.", "/");
    }

    private void send(List<PushSubscription> targets, String title, String body, String url) {
        Map<String, Object> message = Map.of("title", title, "body", body, "url", url);
        for (PushSubscription s : targets) {
            try {
                boolean gone = "web".equals(s.getKind()) ? sendWeb(s, message) : sendExpo(s, message);
                if (gone) {
                    subscriptions.delete(s);
                    log.info("끝난 푸시 등록 삭제: {} {}", s.getKind(), s.getId());
                }
            } catch (Exception e) {
                log.warn("푸시 실패 ({} {}): {}", s.getKind(), s.getId(), e.toString());
            }
        }
    }

    /** @return 등록이 끝났으면(404/410) true */
    private boolean sendWeb(PushSubscription s, Map<String, Object> message) throws Exception {
        if (!webPush.enabled()) {
            return false;
        }
        int status = webPush.send(s.getEndpoint(), s.getP256dh(), s.getAuth(),
                json.writeValueAsString(message).getBytes(StandardCharsets.UTF_8));
        if (status >= 300 && status != 404 && status != 410) {
            log.warn("웹 푸시 응답 {} ({})", status, s.getId());
        }
        return status == 404 || status == 410;
    }

    /** Expo 푸시 서버가 FCM(안드로이드)으로 전달한다. @return 앱이 지워져 토큰이 끝났으면 true */
    private boolean sendExpo(PushSubscription s, Map<String, Object> message) throws Exception {
        Map<String, Object> m = Map.of(
                "to", s.getEndpoint(),
                "title", message.get("title"),
                "body", message.get("body"),
                "data", Map.of("url", message.get("url")),
                "sound", "default",
                "priority", "high");
        HttpRequest req = HttpRequest.newBuilder(EXPO_SEND)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(m)))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        JsonNode ticket = json.readTree(res.body()).path("data");
        if (!"ok".equals(ticket.path("status").asString(""))) {
            log.warn("Expo 푸시 응답 {}: {}", res.statusCode(), res.body());
        }
        return "DeviceNotRegistered".equals(ticket.path("details").path("error").asString(""));
    }
}

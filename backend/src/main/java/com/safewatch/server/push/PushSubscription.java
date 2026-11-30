package com.safewatch.server.push;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 푸시 알림을 받을 곳 하나 (폰 앱 또는 브라우저). schema.sql 의 push_subscriptions 참고. */
@Entity
@Table(name = "push_subscriptions")
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class PushSubscription {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    /** web | expo */
    private String kind;

    /** web: 푸시 서비스 주소 / expo: ExponentPushToken[...] */
    private String endpoint;

    private String p256dh;

    private String auth;

    @Column(name = "created_at")
    private OffsetDateTime createdAt;

    public PushSubscription(UUID userId, String kind, String endpoint, String p256dh, String auth) {
        this.id = UUID.randomUUID();
        this.createdAt = OffsetDateTime.now();
        this.kind = kind;
        this.endpoint = endpoint;
        assignTo(userId, p256dh, auth);
    }

    /** 같은 기기가 다시 등록하면(다른 계정으로 로그인했거나 키가 바뀜) 주인과 키만 바꾼다. */
    public void assignTo(UUID userId, String p256dh, String auth) {
        this.userId = userId;
        this.p256dh = p256dh;
        this.auth = auth;
    }
}

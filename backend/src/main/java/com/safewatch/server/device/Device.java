package com.safewatch.server.device;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 차량에 달린 SafeWatch 장치(라즈베리파이).
 *
 * 이벤트의 주인은 "그 이벤트를 보낸 장치의 주인"이다. 이벤트에 사용자 id 를 따로 적지 않는다 —
 * 두 곳에 적으면 장치 주인이 바뀔 때 어긋난다. users 1─N devices 1─N events.
 *
 * 장치 하나에 주인은 한 명. 사용자가 앱에서 장치 코드를 입력해 등록한다(DeviceController).
 * 장치 자체는 미리 DB 에 있어야 한다 — 앱에서 모르는 코드를 넣으면 새로 만들지 않고 거절(오타로 빈 장치가 생기지 않게).
 */
@Entity
@Table(name = "devices")
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class Device {

    @Id
    private UUID id;

    private String name;

    /** 장치가 스스로 부르는 이름. AI 이벤트 JSON 의 device_id 가 이 값이다 (예: safewatch-dev-001). */
    private String code;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "registered_at")
    private OffsetDateTime registeredAt;

    /**
     * 장치 키의 SHA-256(16진수 64자). 키 원문은 장치(라즈베리파이 설정)에만 있고 서버에는 해시만 둔다 —
     * DB 가 새도 키로 이벤트를 꾸며 보낼 수 없게.
     * null 이면 아직 키를 정하지 않은 장치라 키 없이도 받는다(HW 가 키를 붙이기 전까지의 이행 기간).
     */
    @Column(name = "key_hash")
    private String keyHash;

    /** 아직 서버가 모르는 장치를 처음 등록할 때. */
    public Device(String code, String name, UUID ownerUserId) {
        this.id = UUID.randomUUID();
        this.code = code;
        this.name = name;
        this.ownerUserId = ownerUserId;
        this.registeredAt = OffsetDateTime.now();
    }

    /**
     * 이 장치를 userId 의 것으로 등록한다. 주인이 없으면 가져오고, 이미 내 것이면 이름만 바꾼다.
     * 다른 사람의 장치면 아무것도 바꾸지 않고 false.
     */
    public boolean registerTo(UUID userId, String name) {
        if (ownerUserId != null && !ownerUserId.equals(userId)) {
            return false;
        }
        if (ownerUserId == null) {
            this.registeredAt = OffsetDateTime.now();
        }
        this.ownerUserId = userId;
        this.name = name;
        return true;
    }

    /** 내 장치 등록 해제 — 주인을 비워 다른 계정이 등록할 수 있게. 내 것이 아니면 false. */
    public boolean releaseFrom(UUID userId) {
        if (!userId.equals(ownerUserId)) {
            return false;
        }
        this.ownerUserId = null;
        return true;
    }

    /** 장치가 보낸 키(X-Device-Key)가 맞는가. 키를 정하지 않은 장치는 무엇이든 통과. */
    public boolean acceptsKey(String key) {
        if (keyHash == null) {
            return true;
        }
        // 글자 수가 같은 두 해시를 끝까지 비교한다 — 앞에서부터 틀린 곳에서 멈추면 걸린 시간으로 키를 추측할 수 있다
        return key != null && MessageDigest.isEqual(
                keyHash.getBytes(StandardCharsets.US_ASCII), sha256Hex(key).getBytes(StandardCharsets.US_ASCII));
    }

    /** 키 해시 만들기. 새 키를 정할 때도 같은 값(셸: echo -n 키 | shasum -a 256)을 DB 에 넣는다. */
    static String sha256Hex(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // 모든 자바에 들어 있는 알고리즘이라 일어나지 않는다
        }
    }
}

package com.safewatch.server.device;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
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
}

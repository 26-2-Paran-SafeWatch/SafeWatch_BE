package com.safewatch.server.device;

import com.safewatch.server.event.EventCleanup;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 내 장치 — 로그인한 사용자가 자기 차의 장치를 등록하고 목록을 본다. 실제 주소는 /api/devices.
 *
 * 등록하면 그 장치가 보낸 이벤트(등록 전에 보낸 것 포함)가 내 목록에 보인다. 해제하면 그 장치의 이벤트·영상을 지운다.
 */
@RestController
@RequestMapping("/devices")
public class DeviceController {

    public record DeviceRequest(
            /** 장치 이름. 라즈베리파이 설정의 device_id 와 같아야 한다 (예: safewatch-dev-001). */
            @NotBlank(message = "장치 코드를 입력해 주세요")
            @Size(max = 64, message = "장치 코드는 64자 이하입니다")
            @Pattern(regexp = "[a-z0-9-]+", message = "장치 코드는 영어 소문자·숫자·- 만 씁니다 (예: safewatch-dev-001)")
            String code,
            /** 앱에 보일 이름 (예: 내 차). 비우면 코드를 그대로 쓴다. */
            @Size(max = 40, message = "이름은 40자 이하입니다")
            String name) {
    }

    /** 장치 정보. 주인 id 는 내보내지 않는다(어차피 나). */
    public record DeviceResponse(UUID id, String code, String name, OffsetDateTime registeredAt) {
        static DeviceResponse from(Device d) {
            return new DeviceResponse(d.getId(), d.getCode(), d.getName(), d.getRegisteredAt());
        }
    }

    private final DeviceRepository deviceRepository;
    private final EventCleanup eventCleanup;

    public DeviceController(DeviceRepository deviceRepository, EventCleanup eventCleanup) {
        this.deviceRepository = deviceRepository;
        this.eventCleanup = eventCleanup;
    }

    @GetMapping
    public List<DeviceResponse> myDevices(@AuthenticationPrincipal UUID userId) {
        return deviceRepository.findByOwnerUserIdOrderByRegisteredAtAsc(userId).stream()
                .map(DeviceResponse::from).toList();
    }

    /**
     * 장치 등록.
     *   200 주인 없는 장치를 가져옴 / 이미 내 장치면 이름만 바꿈
     *   404 모르는 코드 — 새로 만들지 않는다(오타로 빈 장치가 생기던 문제, 2026-11-30)
     *   409 다른 사람이 이미 등록한 장치
     *
     * 새 라즈베리파이는 devices 에 미리 넣어 둔다(지금은 safewatch-dev-001, safewatch-dummy-001).
     * ponytail: 두 사람이 주인 없는 같은 장치를 동시에 등록하면 늦게 저장한 쪽이 이긴다(밀리초 단위 경합).
     *           장치 키(다음 단계)가 붙으면 장치가 보여주는 키를 알아야 등록되므로 사실상 사라진다.
     */
    @PostMapping
    public DeviceResponse register(@AuthenticationPrincipal UUID userId, @Valid @RequestBody DeviceRequest request) {
        String name = (request.name() == null || request.name().isBlank()) ? request.code() : request.name().trim();
        Device device = deviceRepository.findByCode(request.code())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "등록되지 않은 장치 코드입니다. 라즈베리파이 설정의 device_id 를 확인해 주세요"));
        if (!device.registerTo(userId, name)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 다른 사용자가 등록한 장치입니다");
        }
        return DeviceResponse.from(deviceRepository.save(device));
    }

    /**
     * 등록 해제 — 알림이 멈추고, 그 장치가 보낸 이벤트·영상을 지운다(2026-12-06).
     * 전에는 남겨 뒀는데, 그러면 이 장치를 다음에 등록한 사람에게 내 차의 위치·속도 기록이 보였다.
     * 장치 자체는 남는다(다른 사람이 등록할 수 있게). 남의 장치·없는 장치는 404.
     */
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> release(@AuthenticationPrincipal UUID userId, @PathVariable UUID id) {
        Device device = deviceRepository.findById(id)
                .filter(d -> d.releaseFrom(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "내 장치가 아닙니다"));
        deviceRepository.save(device);
        eventCleanup.deleteAllOf(List.of(device.getId()));
        return ResponseEntity.noContent().build();
    }
}

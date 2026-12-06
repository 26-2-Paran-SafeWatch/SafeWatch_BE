package com.safewatch.server.event;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    /** 앱 목록 화면용. 내 장치들의 이벤트, 최신 수신순. */
    List<Event> findByDeviceIdInOrderByReceivedAtDesc(Collection<UUID> deviceIds);

    /** 증분 조회용. 앱이 마지막으로 받은 시각 이후 것만 가져간다. */
    List<Event> findByDeviceIdInAndReceivedAtAfterOrderByReceivedAtDesc(Collection<UUID> deviceIds, OffsetDateTime since);

    /** 재전송 중복 판별. AI 의 event_id 는 장치 안에서만 고유하다. */
    Optional<Event> findByDeviceIdAndEventKey(UUID deviceId, String eventKey);

    /**
     * 내 장치가 보낸 이벤트만. 남의 이벤트는 없는 것처럼 비어서 나온다(404 — 있다는 사실도 숨긴다).
     * 이벤트 상세·상태 변경·신고가 함께 쓴다.
     */
    @Query("select e from Event e where e.id = :id and exists "
            + "(select 1 from Device d where d.id = e.deviceId and d.ownerUserId = :userId)")
    Optional<Event> findMine(UUID id, UUID userId);

    /** 탈퇴 — 내 장치들이 보낸 이벤트를 지우기 전에 S3 영상부터 지우려고. */
    List<Event> findByDeviceIdIn(Collection<UUID> deviceIds);

    /** 자동 파기 대상. 영상이 남아 있고 보관 기간이 지난 것. */
    List<Event> findByVideoKeyIsNotNullAndReceivedAtBefore(OffsetDateTime cutoff);
}

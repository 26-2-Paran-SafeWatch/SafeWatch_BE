package com.safewatch.server.event;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 장치들이 보낸 이벤트를 영상(S3)까지 지운다. 장치 등록 해제와 회원 탈퇴가 쓴다.
 *
 * 이벤트에는 그 차의 위치·속도가 들어 있다. 남겨 두면 그 장치를 다음에 등록한 사람에게 앞 주인의 이동 기록이 보인다.
 * 신고 기록은 DB 가 함께 지운다(reports ON DELETE CASCADE).
 */
@Component
public class EventCleanup {

    private final EventRepository eventRepository;
    private final ClipStorage clipStorage;

    public EventCleanup(EventRepository eventRepository, ClipStorage clipStorage) {
        this.eventRepository = eventRepository;
        this.clipStorage = clipStorage;
    }

    /** @return 지운 이벤트 수 */
    public int deleteAllOf(Collection<UUID> deviceIds) {
        if (deviceIds.isEmpty()) {
            return 0;
        }
        List<Event> events = eventRepository.findByDeviceIdIn(deviceIds);
        // S3 부터 — DB 를 먼저 지우면 실패했을 때 어떤 파일이었는지 알 수 없다. S3 삭제가 실패해도 버킷 15일 규칙이 지운다
        events.stream().map(Event::getVideoKey).filter(Objects::nonNull).forEach(clipStorage::delete);
        eventRepository.deleteAll(events);
        return events.size();
    }
}

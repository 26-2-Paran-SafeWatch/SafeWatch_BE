package com.safewatch.server.report;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 신고 기록 — 누가 어떤 이벤트를 언제 신고했는지. reports 테이블과 짝을 이룬다.
 *
 * 이벤트의 status=reported 는 "지금 상태"이고 이것은 "신고한 사실"이다. 이벤트에는 신고한 사람이 남지 않아서 따로 둔다.
 * 이벤트가 지워지면 기록도 함께 지워진다(DB 의 ON DELETE CASCADE).
 */
@Entity
@Table(name = "reports")
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class Report {

    @Id
    private UUID id;

    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "reported_at")
    private OffsetDateTime reportedAt;

    /** 사용자가 덧붙인 메모(선택) */
    private String memo;

    public Report(UUID eventId, UUID userId, String memo) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.userId = userId;
        this.reportedAt = OffsetDateTime.now();
        this.memo = memo;
    }
}

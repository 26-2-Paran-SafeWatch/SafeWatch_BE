package com.safewatch.server.report;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReportRepository extends JpaRepository<Report, UUID> {

    /** 내 신고 목록, 최근 것부터. */
    List<Report> findByUserIdOrderByReportedAtDesc(UUID userId);

    /** 같은 이벤트를 두 번 눌러도 기록은 하나. */
    Optional<Report> findByEventIdAndUserId(UUID eventId, UUID userId);

    /** "미확인으로 되돌리기" — 신고를 취소하면 기록도 지운다. */
    @Transactional
    long deleteByEventIdAndUserId(UUID eventId, UUID userId);
}

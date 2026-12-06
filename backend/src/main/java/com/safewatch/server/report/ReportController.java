package com.safewatch.server.report;

import com.safewatch.server.event.ClipStorage;
import com.safewatch.server.event.Event;
import com.safewatch.server.event.EventRepository;
import com.safewatch.server.event.EventResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 신고. 실제 주소는 /api/reports.
 *
 * 신고하면 기록(reports)이 남고 이벤트 상태가 reported 로 바뀐다. 영상은 무시와 달리 남는다(증거, 2주 뒤 자동 파기).
 * 실제 기관 신고(안전신문고 등)로 넘기는 것은 아직 없다 — 지금은 "신고함"으로 표시하고 증거를 보관하는 데까지.
 */
@RestController
@RequestMapping("/reports")
public class ReportController {

    public record ReportRequest(
            @NotNull(message = "eventId 는 필수입니다") UUID eventId,
            @Size(max = 500, message = "메모는 500자 이하입니다") String memo) {
    }

    /** 신고 기록 + 그 이벤트의 지금 모습(앱이 목록을 바로 갱신하도록). */
    public record ReportResponse(UUID id, OffsetDateTime reportedAt, String memo, EventResponse event) {
    }

    private final ReportRepository reportRepository;
    private final EventRepository eventRepository;
    private final ClipStorage clipStorage;

    public ReportController(ReportRepository reportRepository, EventRepository eventRepository, ClipStorage clipStorage) {
        this.reportRepository = reportRepository;
        this.eventRepository = eventRepository;
        this.clipStorage = clipStorage;
    }

    /** 신고. 남의 이벤트·없는 이벤트는 404. 이미 신고한 이벤트면 기존 기록을 그대로 돌려준다(두 번 눌러도 하나). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ReportResponse report(@AuthenticationPrincipal UUID userId, @Valid @RequestBody ReportRequest request) {
        Event event = eventRepository.findMine(request.eventId(), userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "이벤트를 찾을 수 없습니다: " + request.eventId()));
        event.changeStatus(Event.STATUS_REPORTED);   // reported 는 영상을 지우지 않는다
        Report report = reportRepository.findByEventIdAndUserId(event.getId(), userId)
                .orElseGet(() -> reportRepository.save(new Report(event.getId(), userId, blankToNull(request.memo()))));
        return toResponse(report, eventRepository.save(event));
    }

    /** 내 신고 목록, 최근 것부터. 이벤트가 지워진 신고는 DB 가 함께 지운다. */
    @GetMapping
    public List<ReportResponse> myReports(@AuthenticationPrincipal UUID userId) {
        // ponytail: 신고마다 이벤트를 한 번씩 읽는다. 신고가 수백 건이 되면 findAllById 로 한 번에.
        return reportRepository.findByUserIdOrderByReportedAtDesc(userId).stream()
                .map(r -> toResponse(r, eventRepository.findById(r.getEventId()).orElseThrow()))
                .toList();
    }

    private ReportResponse toResponse(Report r, Event e) {
        return new ReportResponse(r.getId(), r.getReportedAt(), r.getMemo(),
                EventResponse.from(e, clipStorage.playUrl(e.getVideoKey())));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}

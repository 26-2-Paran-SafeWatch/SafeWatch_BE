package com.safewatch.server.device;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 장치 하나에 주인은 한 명 — 남의 장치는 가져갈 수도, 이름을 바꿀 수도 없다. */
class DeviceTest {

    private final UUID me = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void 주인_없는_장치는_가져온다() {
        Device d = new Device("safewatch-dev-001", "차량", null);
        assertTrue(d.registerTo(me, "내 차"));
        assertEquals(me, d.getOwnerUserId());
        assertEquals("내 차", d.getName());
    }

    @Test
    void 내_장치는_이름만_바뀐다() {
        Device d = new Device("safewatch-dev-001", "내 차", me);
        assertTrue(d.registerTo(me, "출근용"));
        assertEquals(me, d.getOwnerUserId());
        assertEquals("출근용", d.getName());
    }

    @Test
    void 해제는_내_장치만_되고_주인이_비면_다른_사람이_등록할_수_있다() {
        Device d = new Device("safewatch-dev-001", "내 차", me);
        assertFalse(d.releaseFrom(other));        // 남이 해제 못 함
        assertEquals(me, d.getOwnerUserId());
        assertTrue(d.releaseFrom(me));
        assertNull(d.getOwnerUserId());
        assertTrue(d.registerTo(other, "새 주인"));
    }

    @Test
    void 남의_장치는_거절하고_아무것도_안_바뀐다() {
        Device d = new Device("safewatch-dev-001", "남의 차", other);
        assertFalse(d.registerTo(me, "뺏은 차"));
        assertEquals(other, d.getOwnerUserId());
        assertEquals("남의 차", d.getName());
    }
}

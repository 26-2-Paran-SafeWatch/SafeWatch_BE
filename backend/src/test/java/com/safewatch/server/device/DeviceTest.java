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
    void 남의_장치는_거절하고_아무것도_안_바뀐다() {
        Device d = new Device("safewatch-dev-001", "남의 차", other);
        assertFalse(d.registerTo(me, "뺏은 차"));
        assertEquals(other, d.getOwnerUserId());
        assertEquals("남의 차", d.getName());
    }
}

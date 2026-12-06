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

    @Test
    void 키를_정한_장치는_맞는_키만_받는다() {
        Device d = new Device("safewatch-dev-001", "차량", null);
        assertTrue(d.acceptsKey(null), "키를 아직 안 정한 장치는 키 없이도 받는다");
        // 셸의 echo -n test-key | shasum -a 256 과 같은 값이어야 README 의 키 발급 절차가 맞다
        assertEquals("62af8704764faf8ea82fc61ce9c4c3908b6cb97d463a634e9e587d7c885db0ef", Device.sha256Hex("test-key"));
        org.springframework.test.util.ReflectionTestUtils.setField(d, "keyHash", Device.sha256Hex("test-key"));
        assertTrue(d.acceptsKey("test-key"));
        assertFalse(d.acceptsKey("wrong-key"));
        assertFalse(d.acceptsKey(null));
        assertFalse(d.acceptsKey(""));
    }
}

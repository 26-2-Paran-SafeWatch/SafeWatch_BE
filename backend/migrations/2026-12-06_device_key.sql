-- 2026-12-06 장치 키 — 이벤트·영상 업로드에 X-Device-Key 를 확인한다.
-- 키 원문은 장치(라즈베리파이 SAFEWATCH_DEVICE_KEY)에만, 서버에는 SHA-256 해시(소문자 16진수 64자)만.
-- null = 아직 키를 정하지 않은 장치 → 키 없이도 받는다(HW 가 헤더를 붙이기 전까지).
ALTER TABLE devices ADD COLUMN IF NOT EXISTS key_hash TEXT
    CHECK (key_hash ~ '^[0-9a-f]{64}$');

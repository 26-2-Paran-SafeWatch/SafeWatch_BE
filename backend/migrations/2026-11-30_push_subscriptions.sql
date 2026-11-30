-- 2026-11-30 푸시 알림 — 받을 곳(기기) 목록. 새 표만 추가하므로 옛 서버에 영향 없음. 여러 번 실행해도 안전하다.
-- 새 jar 보다 먼저 실행한다(없으면 새 서버가 등록·발송 때 오류).
CREATE TABLE IF NOT EXISTS push_subscriptions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind        TEXT NOT NULL CHECK (kind IN ('web','expo')),
    endpoint    TEXT NOT NULL UNIQUE,
    p256dh      TEXT,
    auth        TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_push_subscriptions_user ON push_subscriptions(user_id);

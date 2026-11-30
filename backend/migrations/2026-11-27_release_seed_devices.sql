-- 2026-11-27 로그인별 이벤트 관리 — 시드 장치 2대의 주인을 비운다.
--
-- 이제 이벤트는 "내 장치가 보낸 것"만 보인다. 시드 장치는 로그인할 수 없는 시드 계정(가짜 비밀번호 해시)이
-- 주인이라 그대로 두면 아무도 볼 수 없고 앱에서 등록하려 해도 409 가 난다.
-- 주인을 비워 두면 실제 계정이 앱에서 장치 코드를 입력해 가져간다(먼저 등록한 사람이 주인).
--   safewatch-dev-001   — 강섬희님 라즈베리파이가 쓰는 코드 (실제 이벤트·영상이 여기 붙어 있음)
--   safewatch-dummy-001 — AI 더미 생성기 기본값
--
-- 새 jar 를 올리기 전·후 어느 쪽에 실행해도 된다(칸 변경 없음). 실행:
--   sudo docker exec -i safewatch-db psql -U safewatch -d safewatch < 2026-11-27_release_seed_devices.sql

UPDATE devices SET owner_user_id = NULL
WHERE code IN ('safewatch-dev-001', 'safewatch-dummy-001')
  AND owner_user_id = '11111111-1111-1111-1111-111111111111';

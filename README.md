# SafeWatch — 백엔드

차량 Edge AI(라즈베리파이)가 감지한 위험운전 정보를 사용자 모바일 앱까지 전달하는 서비스.
이 저장소는 그중 **백엔드 서버와 DB**를 담당한다. (담당: 주민규 — 앱 + 백엔드)

## 데이터 흐름

```
[라즈베리파이 Edge AI]      [백엔드 서버]         [React Native 앱]   [폰 로컬 DB]
   위험운전 감지    ──▶   POST /api/events  ──▶   목록/상세 확인  ──▶   offline-first 저장
   영상·위치·점수          PostgreSQL 저장          신고 처리           통신 끊겨도 열람 가능
                          FCM 푸시 발송(예정)
```

앱이 폰에 한 번 더 저장하는 이유는 차량 환경에서 통신이 자주 끊기기 때문이다.
마지막으로 받은 위험 목록을 오프라인에서도 볼 수 있고, 매번 전체를 다시 받지 않아도 된다.

## 폴더 구조

```
SafeWatch/
├── backend/                    # Spring Boot 서버
│   ├── src/main/java/com/safewatch/server/
│   │   ├── ServerApplication.java
│   │   ├── config/WebConfig.java      # 전역 /api 접두사
│   │   ├── config/SecurityConfig.java # Spring Security
│   │   ├── common/ApiExceptionHandler.java   # 오류 응답 변환
│   │   ├── auth/                      # User, UserRepository,
│   │   │                              # SignupRequest, UserResponse,
│   │   │                              # AuthController
│   │   └── event/                     # Event, EventCreateRequest,
│   │                                  # EventStatusUpdateRequest,
│   │                                  # EventResponse,
│   │                                  # EventRepository, EventController
│   ├── src/main/resources/application.yml
│   ├── schema.sql / seed.sql / queries.sql   # docker/initdb 와 동일 내용
│   └── build.gradle
├── device/                     # 라즈베리파이에 올릴 코드
│   └── send_events.py          # 위험 이벤트 전송 (표준 라이브러리만 사용)
├── frontend/
│   └── index.html              # 개발 확인용 웹 콘솔
└── docker/
    ├── docker-compose.yml      # PostgreSQL 16
    └── initdb/                 # 컨테이너 최초 생성 시 자동 실행
        ├── 01-schema.sql
        └── 02-seed.sql
```

## 기술 스택

| 구분 | 선택 |
|---|---|
| 백엔드 | Spring Boot 4.1.1, Java 21, Gradle |
| DB | PostgreSQL 16 (로컬 Docker, 배포 시 AWS RDS) |
| 앱 | React Native (별도 저장소, 미착수) |
| 지도 | 카카오맵 (앱 전용, 서버 API 불필요) |
| 푸시 | FCM (미구현) |
| 인증 | Spring Security + JWT (가입 완료, 로그인 미구현) |

## 실행 방법

### 1. DB 실행

```bash
docker compose -f docker/docker-compose.yml up -d
```

### 2. 비밀값 파일 만들기 (저장소를 새로 받았다면 한 번만)

JWT 비밀키는 저장소에 올라가지 않는다. 이 값을 아는 쪽은 아무 토큰이나 만들어 누구인 척할 수 있기 때문이다. 직접 만들어야 한다.

```bash
mkdir -p backend/config
cat > backend/config/application.yml <<EOF
safewatch:
  jwt:
    secret: $(openssl rand -base64 48)
EOF
```

스프링이 실행 폴더의 `config/` 를 자동으로 읽고 `src/main/resources` 의 같은 설정보다 우선한다. 그래서 실행할 때 따로 붙일 것이 없다.

이 파일이 없으면 서버가 뜨지 않는다. 배포 환경에서는 이 파일 대신 `JWT_SECRET` 환경변수를 쓴다.

웹 푸시를 로컬에서 시험하려면 VAPID 키도 같은 파일에 넣는다(없으면 웹 푸시만 꺼지고 서버는 뜬다). 키는 한 번 컴파일한 뒤 만든다.

```bash
cd backend && ./gradlew compileJava
java -cp "build/classes/java/main:$(find ~/.gradle/caches -name 'jjwt-api-0.12.6.jar' | head -1)" com.safewatch.server.push.WebPush
# 나온 두 값을 backend/config/application.yml 의 safewatch.push.vapid.public-key / private-key 로
```

배포 서버는 `/opt/safewatch/app.env` 의 `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`(서버 안에서 만들어 넣음, 밖으로 꺼내지 않음).

### 3. 서버 실행

```bash
cd backend
./gradlew bootRun          # http://localhost:8080
```

### 4. 확인

```bash
curl http://localhost:8080/api/events     # 시드 이벤트 3건이 JSON 으로 반환되면 성공
```

### 실행 전 포트 확인 (중요)

이 프로젝트에서 가장 자주 막힌 원인이 포트 충돌이다. 실행이 안 되면 코드부터 의심하지 말고 포트를 먼저 본다.

```bash
lsof -nP -iTCP:8080 -sTCP:LISTEN     # 서버 포트
lsof -nP -iTCP:5432 -sTCP:LISTEN     # DB 포트
```

- **8080이 이미 잡혀 있으면** 서버가 이미 떠 있는 것이다. 또 실행하면 `Port 8080 was already in use` 와 함께 `BUILD FAILED` 가 뜬다. 빌드 실패처럼 보이지만 코드 문제가 아니다.
  - 기존 것 내리기: `kill $(lsof -tnP -iTCP:8080 -sTCP:LISTEN)`
  - 또는 다른 포트로 띄우기: `./gradlew bootRun --args='--server.port=8081'`
- **5432에 brew PostgreSQL이 붙어 있으면** 서버가 Docker DB가 아닌 brew DB에 연결되어 `FATAL: role "safewatch" does not exist` 가 난다. brew 쪽을 끈다.
  - `brew services stop postgresql@18`
  - brew는 로그인할 때 자동으로 다시 켜지므로 다음 날 재발할 수 있다.

### 코드를 고쳤는데 반영이 안 될 때

`bootRun`은 실행 시점의 빌드를 사용한다. 파일만 저장하고 서버를 재시작하지 않으면 **새로 만든 컨트롤러가 404** 로 나온다. 저장 후에는 반드시 서버를 껐다 켠다.

## API 규칙

**모든 엔드포인트는 `/api` 접두사를 쓴다.** 접두사는 `config/WebConfig.java` 가 `@RestController` 전체에 자동으로 붙인다.

```java
@RestController
@RequestMapping("/events")     // 컨트롤러에는 자원 경로만 쓴다
// 실제 주소 → /api/events
```

컨트롤러에 `/api` 를 직접 쓰지 않는다. 새 컨트롤러를 추가할 때 접두사를 빠뜨릴 수 없으므로 규칙이 갈라지지 않는다.

## API 명세 (17개)

| 분류 | 기능 | Method | URI | 상태 |
|---|---|---|---|---|
| 인증 | 회원가입 | POST | `/api/auth/signup` | **구현됨** |
| 인증 | 로그인 (JWT 발급) | POST | `/api/auth/login` | **구현됨** |
| 인증 | 내 정보 조회 | GET | `/api/auth/me` | **구현됨** (로그인 필요) |
| 인증 | 회원 탈퇴 | DELETE | `/api/auth/me` | **구현됨** (로그인 필요) — 계정·내 장치의 이벤트·영상·신고 기록·푸시 등록 삭제, 장치 등록 해제 |
| 푸시 | 웹 푸시 공개 키 | GET | `/api/push/vapid-public-key` | **구현됨** (로그인 필요) |
| 푸시 | 알림 받을 곳 등록 (웹·앱) | POST | `/api/push/subscriptions` | **구현됨** (로그인 필요) — 명세의 "FCM 토큰 등록" |
| 푸시 | 알림 받을 곳 해제 (로그아웃) | DELETE | `/api/push/subscriptions` | **구현됨** (로그인 필요) |
| 이벤트 | 위험 이벤트 업로드 (장치) | POST | `/api/events` | **구현됨** |
| 이벤트 | 영상 클립 업로드 (장치) | PUT | `/api/events/clip` | **구현됨** |
| 이벤트 | 위험 이벤트 목록 | GET | `/api/events?since=` | **구현됨** (로그인 필요) |
| 이벤트 | 이벤트 상세 | GET | `/api/events/{id}` | **구현됨** (로그인 필요) |
| 이벤트 | 이벤트 상태 변경 | PATCH | `/api/events/{id}` | **구현됨** (로그인 필요) |
| 장치 | 내 장치 목록 | GET | `/api/devices` | **구현됨** (로그인 필요) |
| 장치 | 장치 등록 | POST | `/api/devices` | **구현됨** (로그인 필요) |
| 장치 | 장치 등록 해제 | DELETE | `/api/devices/{id}` | **구현됨** (로그인 필요) |
| 신고 | 신고 등록 | POST | `/api/reports` | **구현됨** (로그인 필요) |
| 신고 | 내 신고 목록 | GET | `/api/reports` | **구현됨** (로그인 필요) |

로그인하면 JWT 를 받고, 이후 요청은 `Authorization: Bearer <token>` 헤더를 붙인다. 토큰이 없거나 가짜·위조·만료(2시간)면 **401**.

**이벤트는 내 장치가 보낸 것만 보인다(2026-11-30).** 이벤트의 주인은 그 이벤트를 보낸 장치의 주인이다(users 1─N devices 1─N events, 이벤트에 사용자 id 를 따로 두지 않음). 장치를 등록하기 전에는 목록이 비어 있고, 등록하면 그 장치가 전에 보낸 이벤트까지 보인다. 남의 이벤트 상세·상태 변경은 **404**(403 이면 그 id 가 있다는 사실이 새어 나간다).

장치 등록 `POST /api/devices` `{"code": "safewatch-dev-001", "name": "내 차"}` — `code` 는 라즈베리파이 설정의 `device_id`(영어 소문자·숫자·`-`), `name` 은 선택.

| 상황 | 응답 |
|---|---|
| 주인 없는 장치 / 이미 내 장치(이름 변경) | 200 |
| 모르는 코드 | 404 "등록되지 않은 장치 코드입니다" — 새로 만들지 않는다(오타로 빈 장치가 생기지 않게) |
| 다른 사람이 등록한 장치 | 409 "이미 다른 사용자가 등록한 장치입니다" |
| 형식 오류 | 400 |

등록 해제 `DELETE /api/devices/{id}` → 204 (내 장치가 아니면 404). 주인을 비우고 **그 장치가 보낸 이벤트·영상(S3)을 지운다**(2026-12-06, `EventCleanup`). 전에는 남겨 뒀는데, 그러면 그 장치를 다음에 등록한 사람에게 앞 주인의 위치·속도 기록이 보였다. 장치 자체는 남아 다른 계정이 등록할 수 있다.

**장치 코드는 라즈베리파이 설정의 `device_id`** 다. 지금 우리 장치는 AI 기본 설정(`ai/configs/default.yaml` 의 `device_id: safewatch-dev-001`)을 그대로 쓰는 **`safewatch-dev-001` 한 대**. 새 장치는 `devices` 에 미리 넣어 둔다(앱에서 만들 수 없음). 장치 하나에 주인은 한 명이고, 지금은 코드만 알면 주인 없는 장치를 가져갈 수 있다.
이벤트 업로드와 영상 클립 업로드는 앱이 아니라 **라즈베리파이 장치**가 호출한다. 로그인 대신 **장치 키**로 확인한다(아래).

### 장치 키 (2026-12-06)

장치 이름(`safewatch-dev-001`)만 알면 누구나 그 차의 이벤트를 꾸며 보내고, 주인에게 가짜 위험 알림을 보낼 수 있었다. 그래서 장치마다 키를 하나 정해 두 업로드 요청에 헤더로 붙인다.

```
X-Device-Key: <장치 키>          # POST /api/events, PUT /api/events/clip 둘 다
```

| 장치의 `key_hash` | 키 없음 | 틀린 키 | 맞는 키 |
|---|---|---|---|
| 비어 있음 (지금 모든 장치) | 받음 | 받음 | 받음 |
| 정해 둠 | **401** | **401** | 받음 |

- 서버에는 키 원문이 아니라 **SHA-256 해시**(소문자 16진수 64자, DB CHECK)만 둔다. DB 가 새도 키로 꾸며 보낼 수 없게. 비교는 시간 차이로 키를 추측하지 못하게 `MessageDigest.isEqual`(`Device.acceptsKey`, 단위 테스트 `DeviceTest`).
- **키가 비어 있는 장치는 예전처럼 받는다** — HW 가 헤더를 붙이기 전에 키를 정하면 실제 업로드가 401 로 막히기 때문이다. HW 가 준비되면 아래 순서로 켠다.

```bash
# 1) 키 만들기 (내 노트북에서). 원문은 중요자료 폴더에만 두고 HW 에게 따로 전달 — 깃·노션·채팅에 붙이지 않는다
K=$(openssl rand -hex 24); echo "$K" > ~/Desktop/SafeWatch/중요자료/device-key-safewatch-dev-001.txt
# 2) HW: 라즈베리파이 환경변수 SAFEWATCH_DEVICE_KEY 에 키를 넣고 두 요청에 X-Device-Key 헤더를 붙인다
# 3) 서버에 해시만 넣는다 (HW 반영 확인 후)
H=$(printf %s "$K" | shasum -a 256 | cut -c1-64)
ssh ... "sudo docker exec safewatch-db psql -U safewatch -d safewatch -c \"update devices set key_hash='$H' where code='safewatch-dev-001'\""
# 되돌리기: key_hash = null
```

### 스키마를 바꿔야 할 때

`docker/initdb` 의 SQL 은 **컨테이너를 처음 만들 때만** 실행된다. 이미 돌고 있는 DB 에는 파일만 고쳐서는 반영되지 않는다. 두 곳을 모두 손봐야 한다.

```bash
# 1) 돌고 있는 DB 에 직접 적용
docker exec -i safewatch-db psql -U safewatch -d safewatch <<'SQL'
ALTER TABLE ... ;
SQL

# 2) 파일도 같이 수정 (다음에 새로 만들 때 반영되도록)
#    backend/schema.sql 을 고치고 docker/initdb/01-schema.sql 로 복사
cp backend/schema.sql docker/initdb/01-schema.sql
```

파일과 실제 DB 가 같은지 확인하려면 임시 DB 에 파일만으로 스키마를 세워 비교한다.

```bash
docker exec safewatch-db psql -U safewatch -d postgres -c "CREATE DATABASE schemacheck;"
docker exec -i safewatch-db psql -U safewatch -d schemacheck < backend/schema.sql
# 두 DB 의 테이블/컬럼 목록 비교 후
docker exec safewatch-db psql -U safewatch -d postgres -c "DROP DATABASE schemacheck;"
```

## 엔티티와 DTO

`Event` 엔티티는 **DB 에 어떻게 저장할지**만 정한다. 밖으로 나가고 들어오는 모양은 별도 객체가 정한다.

| 클래스 | 역할 |
|---|---|
| `Event` | events 테이블 매핑 (DB 전용) |
| `EventCreateRequest` | 장치가 보내는 등록 요청 |
| `EventStatusUpdateRequest` | 앱이 보내는 상태 변경 요청 |
| `EventResponse` | 앱에 돌려주는 응답 |

**엔티티를 그대로 주고받지 않는 이유.** 한 클래스가 저장과 노출을 겸하면 DB 에 있는 값이 전부 그대로 밖으로 나간다. 예를 들어 곧 만들 `User` 엔티티에는 `password_hash` 가 있어야 로그인 대조를 할 수 있는데, 엔티티를 그대로 응답에 쓰면 내 정보 조회 한 번에 비밀번호 해시가 함께 나간다.

받는 쪽도 마찬가지다. 등록 요청을 엔티티로 직접 받으면 장치가 `status` 를 `reported` 로 넣어 보낼 수 있다. `EventCreateRequest` 에는 그 필드가 아예 없으므로 서버가 정하는 값을 장치가 건드릴 수 없다.

## 이벤트 API 사용법

### 등록 — 라즈베리파이가 호출

본문은 **AI 파트 이벤트 JSON 그대로**다(SafeWatch_AI `docs/event-schema.md` v0.7, 5.1 확정안). AI 의 `src/event/builder.py` 나 `scripts/generate_dummy_event.py` 가 만든 JSON 을 변환 없이 보내면 된다. 그래서 이 요청만 필드 이름이 snake_case 다. 2026-11-02 에 이 형식으로 바꿨다.

```bash
python3 ai/scripts/generate_dummy_event.py --count 3 --output /tmp/samples   # AI 더미 생성기
curl -X POST http://localhost:8080/api/events \
  -H 'Content-Type: application/json' --data @/tmp/samples/evt_....json
```

```json
{
  "event_id": "evt_20261102_143022_001",
  "device_id": "safewatch-dummy-001",
  "timestamp": "2026-11-02T14:30:22.451+09:00",
  "risk": { "score": 78, "level": "high", "types": ["lane_departure", "weaving"] },
  "indicators": { "observation_window_sec": 10.0, "lane_departure_duration_sec": 2.8, "direction_changes_count": 4 },
  "target_vehicle": { "track_id": 17, "tracked_duration_sec": 12.4, "avg_detection_confidence": 0.87 },
  "location": { "latitude": 37.32, "longitude": 126.83, "speed_kmh": 62.5, "heading": 271.3 },
  "clip": { "filename": "evt_20261102_143022_001.mp4", "duration_sec": 15, "resolution": "1280x720", "blurred": true },
  "meta": { "model_version": "yolov8n-safewatch-v0.3", "rule_version": "risk-v1.2" }
}
```

| 필드 | 필수 | 규칙 |
|---|---|---|
| `event_id` | ✓ | 장치 안에서 고유한 번호 |
| `device_id` | ✓ | **등록된 장치 이름** (`devices.code`). 지금은 `safewatch-dev-001`, `safewatch-dummy-001` |
| `timestamp` | ✓ | ISO 8601, 타임존 포함 |
| `risk.score` | ✓ | 0~100 |
| `risk.level` | ✓ | `low` / `medium` / `high` |
| `risk.types` | ✓ | 1개 이상. `lane_departure` / `weaving` / `swerving` / `drifting` / `speed_irregular` |
| `indicators`, `target_vehicle`, `clip`, `meta` | | 받은 그대로 저장 (키를 고정하지 않음) |
| `location` | | GPS 를 못 잡으면 통째로 빼도 된다 |

| 상황 | 응답 |
|---|---|
| 정상 등록 | 201, `Location` 헤더에 상세 주소 |
| 같은 장치가 같은 `event_id` 재전송 | 200, 기존 이벤트 반환 (중복 생성 안 됨) |
| 규칙 위반 (예: 모르는 `risk.types`) | 400, `errors` 에 어느 필드가 왜 틀렸는지 |
| 등록되지 않은 `device_id` | 400, "등록되지 않은 장치입니다" |

**같은 id 를 다시 보내면 왜 409 가 아니라 200 인가.** 차량은 통신이 자주 끊긴다. 장치가 이벤트를 보냈는데 응답을 못 받으면 같은 것을 다시 보낸다. 이때 409(충돌)를 주면 장치는 실패로 보고 계속 재시도한다. 중복 전송이 안전하도록 이미 받은 이벤트면 그대로 200 을 돌려준다.

**서버가 id 를 따로 매기는 이유.** AI 의 `event_id` 는 `evt_날짜_시각_순번` 이라 **차 두 대가 같은 초에 감지하면 똑같아진다.** 이걸 그대로 고유 키로 쓰면 나중 것이 중복으로 처리돼 사라진다. 그래서 서버는 자기 UUID(`id`)를 쓰고, AI 번호는 `eventKey` 로 따로 두어 **(장치, eventKey) 짝**으로 중복을 판별한다.

**응답(앱용)은 camelCase** 다: `riskScore`, `riskLevel`, `riskTypes`, `indicators`, `speedKmh`, `clip`, `videoUrl` 등. `target_vehicle`, `meta` 는 저장만 하고 앱에는 내보내지 않는다(디버깅용).

### 영상 클립 업로드 — 라즈베리파이가 호출 (2026-11-19)

이벤트 JSON 을 먼저 보낸 뒤, 그 이벤트의 mp4 를 **본문 그대로** 보낸다. 정차 후 WiFi 로 몇 시간 늦게 와도 된다(AI 문서 C안).

```bash
curl -X PUT "https://safewatch.co.kr/api/events/clip?device_id=safewatch-dev-001&event_id=evt_20261119_143022_001" \
  -H 'Content-Type: video/mp4' --data-binary @evt_20261119_143022_001.mp4
```

| 상황 | 응답 | 장치(HW 큐) |
|---|---|---|
| 저장됨 / 같은 클립 재전송 | 200 | 완료 |
| 등록 안 된 장치 | 400 | 포기 |
| 이벤트 JSON 이 아직 없음 | 404 | 포기 |
| 이미 파기됐거나(무시·2주) 사용자가 무시함 | 410 | 포기 — 받자마자 지울 영상이라 안 받는다 |
| Content-Length 없음 / 50MB 초과 / mp4 아님 | 411 / 413 / 415 | 포기 |
| S3 오류 | 5xx | 나중에 재시도 |

- **저장소는 S3** (`safewatch-clips-479365371969`, 서울). 외부 공개 차단, 저장 시 암호화, **버킷 규칙으로 15일 뒤 자동 삭제**(서버가 놓쳐도 안전망).
- 서버는 영상을 메모리에 담지 않고 S3 로 흘려보낸다. 장치는 S3 에 직접 올리지 않는다 — 장치에 AWS 열쇠를 넣지 않고, HW 가 요청 한 번이면 되게.
- DB 에는 S3 파일 이름(`video_key`, `clips/{id}.mp4`)만 둔다. 앱 응답의 `videoUrl` 은 **볼 때마다 만드는 1시간짜리 임시 재생 주소**다(버킷이 비공개라).
- **파기 때 S3 파일도 지운다** — 무시하면 즉시, 서버가 받은 지 2주 뒤 자동(`VideoRetentionJob`). S3 삭제가 실패해도 15일 규칙이 지운다.
- 서버 권한: EC2 에 붙인 IAM 역할 `SafeWatchServerRole`(이 버킷 파일 올리기·읽기·지우기만). 서버에 열쇠 파일이 없다. 로컬에서 띄울 때는 `AWS_PROFILE=safewatch` 로 노트북 키를 쓴다(없으면 업로드는 실패하고 재생 주소만 비어 나온다).
- 장치는 `https://safewatch.co.kr`(nginx, 업로드 50MB)로 보낸다. 8080 은 2026-12-06 닫았다(서버는 127.0.0.1 에서만 듣는다).

### 목록 / 상세

```bash
curl http://localhost:8080/api/events                              # 전체, 수신 최신순
curl "http://localhost:8080/api/events?since=2026-09-10T00:00:00%2B09:00"   # 증분
curl http://localhost:8080/api/events/{id}                         # 상세, 없으면 404
```

### 신고 — 앱에서 (2026-12-06)

```bash
curl -X POST https://safewatch.co.kr/api/reports -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"eventId": "<이벤트 id>", "memo": "선택"}'
```

- 신고 기록(`reports`: 누가·언제·메모)이 남고 이벤트가 `reported` 가 된다. 응답은 기록 + 이벤트(앱이 목록을 바로 갱신). 영상은 남는다(2주 뒤 자동 파기).
- 남의 이벤트·없는 이벤트 404, 같은 이벤트를 다시 신고하면 기존 기록 그대로(201, 하나만).
- `GET /api/reports` — 내 신고 목록(최근 것부터, 이벤트 포함).
- "미확인으로 되돌리기"(`PATCH status=new`) 하면 신고 기록도 지운다.
- 외부 기관(안전신문고 등)으로 넘기지 않는다 — 앱 안의 기록과 증거 보관까지. 이용약관에도 적었다.

### 상태 변경 — 앱에서 무시/되돌리기

```bash
curl -X PATCH http://localhost:8080/api/events/{id} \
  -H 'Content-Type: application/json' \
  -d '{"status": "reported"}'
```

| status | 뜻 |
|---|---|
| `new` | 아직 확인 안 함 (등록 시 기본값) |
| `reviewed` | 확인하고 넘김 (무시) |
| `reported` | 신고함 |

바꿀 수 있는 값은 `status` 하나뿐이다. 위험도·위치·시각은 장치가 보낸 사실이므로 나중에 고칠 수 없다. 엔티티에 세터를 열지 않고 `changeStatus()` 메서드만 둔 이유다.

허용되지 않는 값이면 400, 없는 이벤트면 404.

### 영상 보관·파기 (2026-10-26)

영상은 신고용 증거라서, 목적이 끝나면 서버가 지운다. 앱이 꺼져 있어도 규칙이 지켜지도록 서버가 집행한다.

| 경우 | 처리 |
|---|---|
| `reviewed`(무시)로 바뀜 | 그 요청 안에서 즉시 파기 |
| 서버가 받은 지 2주 지남 | 신고 여부와 관계없이 자동 파기 (`VideoRetentionJob`, 매시 정각 + 서버 기동 시) |

- 파기 = `video_url`·`thumb_url` 을 비우고 `video_deleted_at` 에 시각을 남긴다. 응답에는 `videoExpiresAt`(자동 파기 예정)과 `videoDeletedAt` 이 함께 나간다.
- 기준 시각은 `detected_at` 이 아니라 `received_at` 이다. 장치 시계가 틀리면 받자마자 파기되는 사고를 막기 위해서다.
- 보관 기간은 `Event.VIDEO_RETENTION` 한 곳에만 있다. 이용약관에 적을 값이므로 바꿀 때는 약관도 같이 고친다.
- S3 파일도 같이 지운다(2026-11-19). 장치 등록 해제·회원 탈퇴 때는 그 장치의 이벤트와 영상을 통째로 지운다(2026-12-06).
- 이용자에게 알리는 문구는 **이용약관·개인정보처리방침** `https://safewatch.co.kr/terms.html`(`frontend/public/terms.html`). 보관 기간·수집 항목을 바꾸면 이 페이지와 시행일도 고친다.
- 이유(법적 문제·용량)는 노션 9,10주차 페이지에 정리.

### 참고

`since` 는 앱이 마지막으로 받은 시각 이후 것만 가져가는 증분 동기화용이다. 매번 전체를 다시 받지 않아도 되므로 offline-first 설계와 맞물린다. URL 에 넣을 때 `+` 는 `%2B` 로 써야 한다.


## 인증

### 회원가입

```bash
curl -X POST http://localhost:8080/api/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"email":"mingyu@ajou.ac.kr","password":"safewatch1234","displayName":"주민규"}'
```

비밀번호는 8자 이상 64자 이하. 응답에는 `id`, `email`, `displayName`, `createdAt` 만 담기고 **비밀번호 해시는 나가지 않는다**(`UserResponse`).

| 상황 | 응답 |
|---|---|
| 정상 가입 | 201 |
| 이미 가입된 이메일 | 409 |
| 이메일 형식 오류, 짧은 비밀번호 | 400, 필드별 사유 |

비밀번호는 BCrypt 로 해시해서 저장한다. BCrypt 는 일부러 느린 해시라, 비밀번호를 훔친 쪽이 후보를 대입해보는 속도도 같이 느려진다. 소금값이 매번 달라 같은 비밀번호라도 저장된 해시는 서로 다르다.

### Spring Security 설정에서 주의할 것

`SecurityConfig` 는 넣는 순간 **모든 요청을 막는 것이 기본값**이다. 열 곳을 직접 적어야 한다.

현재 열어둔 곳은 회원가입·로그인, 그리고 장치가 부르는 `POST /api/events`·`PUT /api/events/clip` 뿐이다(2026-11-19 인증 2단계). 나머지는 `JwtAuthFilter` 가 토큰에서 꺼낸 사용자가 있어야 통과하고, 없으면 401 이다(스프링 기본값 403 을 `HttpStatusEntryPoint` 로 바꿈). 장치 쪽은 토큰 대신 장치 키(`X-Device-Key`)를 컨트롤러가 확인한다(위 "장치 키").

그리고 **오류 응답 경로도 함께 열어야 한다.**

```java
.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
```

404 나 409 같은 응답은 컨트롤러가 직접 만들지 않는다. 예외를 던지면 톰캣이 오류 본문을 만들려고 내부 요청을 한 번 더 보내는데, 이 줄이 없으면 그 내부 요청이 막혀 **원래 만들려던 404 대신 본문 없는 403** 이 나간다.

### 회원 탈퇴 (2026-12-06)

`DELETE /api/auth/me` → 204. 되돌릴 수 없다. 내 장치들이 보낸 이벤트·영상(S3)을 지우고(`EventCleanup`) 계정을 지운다. 나머지는 DB 규칙이 처리한다 — 장치는 주인만 비고(`ON DELETE SET NULL`), 신고 기록·푸시 등록은 같이 지워진다(`ON DELETE CASCADE`). 앱은 맨 아래 "회원 탈퇴"(두 번 눌러야 실행).

### 운영 서버 보안 (2026-12-06)

| 무엇 | 어떻게 |
|---|---|
| 8080 닫기 | 보안 그룹에서 8080 규칙 삭제 + `app.env` 의 `SERVER_ADDRESS=127.0.0.1`(서버가 nginx 에게만 열림). 열린 포트는 80(→https)·443·22(내 IP 만) |
| 로그인 시도 제한 | nginx `limit_req` — `/api/auth/login`·`/api/auth/signup` 은 IP 당 분당 10번(한꺼번에 10번까지), 넘으면 **429**. 앱은 "1분 뒤 다시 시도" 문구 |
| 접속 기록에 실제 IP | `SERVER_TOMCAT_ACCESSLOG_REQUEST_ATTRIBUTES_ENABLED=true` — 전에는 nginx 를 거친 요청이 전부 127.0.0.1 로 찍혀 누가 무차별 대입했는지 알 수 없었다. 시간 단위도 `(%{ms}T ms)` 로 바로잡음(전에는 마이크로초를 ms 로 표시) |
| AWS 작업 | 루트 키 대신 IAM 사용자 `safewatch-backend`(EC2·S3 전체, CloudTrail 읽기 — IAM 은 못 바꿈). 노트북 `AWS_PROFILE=safewatch` 가 이 사용자, 루트 키는 `safewatch-root` 로 따로 둠 |

nginx 설정(서버 `/etc/nginx/sites-enabled/safewatch`, 저장소에는 없음 — 바꾸기 전 백업 `/opt/safewatch/nginx-safewatch.bak-2026-12-06`):

```nginx
limit_req_zone $binary_remote_addr zone=auth:1m rate=10r/m;   # server 블록 밖
location ~ ^/api/auth/(login|signup)$ {
    limit_req zone=auth burst=10 nodelay;
    limit_req_status 429;
    proxy_pass http://127.0.0.1:8080;   # 나머지 proxy_set_header 는 /api/ 와 같게
}
```

SSH 는 IP 한 개(/32)씩만 연다. 새 장소에서 접속이 안 되면:

```bash
IP=$(curl -s https://checkip.amazonaws.com)
AWS_PROFILE=safewatch aws ec2 authorize-security-group-ingress --region ap-northeast-2 --group-id sg-06f5dfd9d6c8800e5 \
  --ip-permissions "IpProtocol=tcp,FromPort=22,ToPort=22,IpRanges=[{CidrIp=$IP/32,Description=laptop-$(date +%F)}]"
```

### 오류 사유 문구

Spring Boot 는 기본적으로 오류 메시지를 감춘다. 메시지에 DB 구조나 내부 경로가 딸려 나가면 공격에 힌트가 되기 때문이다. 그래서 전체를 여는 대신 `ApiExceptionHandler` 가 `ResponseStatusException` 을 직접 받아, 우리가 적은 문구만 골라서 내려준다.

```json
{"title":"Conflict","status":409,"detail":"이미 가입된 이메일입니다"}
```


## 장치 연동

`device/send_events.py` 는 라즈베리파이가 서버로 위험 이벤트를 올리는 코드다.
표준 라이브러리만 쓰므로 라즈베리파이에 따로 설치할 것이 없다.

```bash
python3 device/send_events.py --server https://safewatch.co.kr
python3 device/send_events.py --server https://safewatch.co.kr --interval 3 --count 10
```

### 두 종류의 실패를 다르게 처리한다

| 상황 | 처리 | 이유 |
|---|---|---|
| 서버에 닿지 못함 | 쌓아두고 다음에 재전송 | 터널·지하주차장. 우리 잘못이 아니므로 버리면 안 된다 |
| 서버가 거절(4xx) | 버림 | 보낸 값이 잘못된 것이라 다시 보내도 결과가 같다 |

구분하지 않으면 잘못된 요청을 영원히 재시도하면서 큐가 계속 불어난다.

같은 이벤트를 다시 보내도 서버가 `200` 으로 받아주므로(`POST /api/events` 참고) 중복이 쌓이지 않는다.

### 실제 라즈베리파이에 올릴 때 바꿔야 하는 것

1. **서버 주소** — 실행 인자로 넘긴다. 같은 네트워크에 있어야 한다.
2. **장치 id** — `devices` 테이블에 등록된 값이어야 한다. 없는 값은 `400` 으로 거절된다.
3. **`make_event()` 내부** — 지금은 무작위로 만든다. AI 파트의 실제 감지 결과로 교체할 자리다.

### 아직 없는 것 (실제 차량 운용 전 필요)

- **자동 실행** — 시동을 걸면 알아서 돌아야 한다. systemd 서비스 등록 필요.
- **쌓아둔 것의 파일 저장** — 지금은 메모리에만 있어 전원이 꺼지면 사라진다. 차는 시동을 끄면 장치도 꺼지므로 터널에서 쌓아둔 것을 주차하며 잃는다.
- **시계 보정** — 라즈베리파이는 시계용 배터리가 없어 전원이 꺼지면 시각을 잊는다. 부팅 후 인터넷에 붙기 전까지 `detected_at` 이 틀릴 수 있다. 서버가 `received_at` 을 따로 적는 이유가 이것이다.

## DB 스키마

`docker/initdb/01-schema.sql` 에 정의. 4개 테이블.

```
users 1──N devices 1──N events 1──N reports
users 1──N reports
users 1──N user_fcm_tokens
```

| 테이블 | 주요 컬럼 |
|---|---|
| users | id(UUID PK), email(unique), password_hash, display_name, created_at |
| devices | id(UUID PK), name, code(unique, 장치 이름 = AI 의 device_id), owner_user_id(FK→users), registered_at, key_hash(장치 키의 SHA-256, 2026-12-06) |
| events | id(UUID PK), device_id(FK→devices), event_key, detected_at, received_at, risk_score, risk_level, risk_types(배열), indicators·target_vehicle·clip·meta(JSONB), latitude, longitude, speed_kmh, heading, video_url, thumb_url, video_deleted_at, status, created_at. UNIQUE(device_id, event_key) |
| reports | id(UUID PK), event_id(FK→events), user_id(FK→users), reported_at, memo |
| user_fcm_tokens | id(UUID PK), user_id(FK→users), token(unique), platform, created_at, updated_at |

제약: `risk_types` 는 1개 이상이고 `lane_departure / weaving / swerving / drifting / speed_irregular` 안에서만, `risk_level` 은 `low / medium / high`, `risk_score` 는 0~100, `status` 는 `new / reviewed / reported`(기본 `new`).

### 설계 결정과 이유

- **id를 자동증가가 아닌 UUID로** — 통신이 끊겼다 몰아서 올라올 때 번호가 꼬이지 않게. 처음엔 장치가 만든 UUID 를 그대로 썼는데, AI 형식으로 바꾸면서(2026-11-02) 서버가 매기고 장치 번호는 `event_key` 로 분리했다. AI 번호는 장치끼리 겹칠 수 있기 때문이다.
- **AI 가 정하는 값은 해석하지 않고 저장** — 위험 종류·등급·근거 수치는 AI 가 기준을 바꾸는 값이다. 서버가 의미를 알면 AI 가 바뀔 때마다 서버도 고쳐야 한다. 그래서 `indicators` 등은 JSONB 로 받은 그대로 둔다. 단 앱이 화면에 쓰는 `risk_types`·`risk_level` 은 DB CHECK 로 허용값을 강제한다.
- **시각을 둘로 분리** — `detected_at`(장치가 감지한 시각)과 `received_at`(서버가 받은 시각)은 통신 지연 때문에 다를 수 있다.
- **영상은 URL만 저장** — 파일은 용량이 크므로 스토리지에 두고 DB에는 링크만 남긴다.
- **`ddl-auto: none`** — 스키마는 SQL로 직접 만들었으므로 JPA가 건드리지 않게 한다.
- **FCM 토큰을 users 컬럼이 아니라 별도 테이블로** — 한 사람이 폰을 두 대 쓰거나 기기를 바꿀 수 있다. 컬럼 하나로 두면 새 폰에서 로그인할 때 이전 폰이 알림을 못 받는다. `token` 을 UNIQUE 로 둔 것은 같은 폰이 두 사용자에게 동시에 묶이지 않게 하기 위해서다.

## 알려진 개선 과제

현재 동작에는 지장이 없지만 다음 작업 때 함께 정리할 것들.

- **장치 등록이 코드만으로 됨** — 주인 없는 장치는 코드를 아는 누구나 가져갈 수 있다. 장치 키를 켠 뒤 등록할 때도 키를 묻게 바꾼다.
- **탈퇴한 계정의 토큰** — 탈퇴 후에도 그 토큰은 만료(2시간)까지 형식상 유효하다(목록은 비어 나오고, 장치 등록은 500). 앱은 탈퇴 즉시 토큰을 지운다.

## 다음 할 일

1. **장치 키 켜기** — HW(강섬희)가 `X-Device-Key` 헤더를 붙이면 `safewatch-dev-001` 에 키 해시를 넣는다(위 "장치 키" 순서). 그다음 장치 등록에도 키 확인
2. **실기기 확인** — 새 APK 로 앱 푸시·로그인 유지, 아이폰 홈 화면 웹앱 푸시
3. 이용약관의 운영자 연락처(팀 대표 메일) 채우기
4. 학기 끝 정리 — 도메인 자동 갱신 끄기, 고정 IP 해제, S3 버킷 삭제, EC2 종료, IAM 사용자 `safewatch-backend` 삭제

## 외부 의존

- **AI 파트(설만수)** — 라즈베리파이가 보내는 실제 이벤트 JSON 형태가 아직 미확정. 모델 완성 후 전달받아 `events` 필드(특히 `risk_type` 종류, `risk_score` 범위, 번호판·영상 전달 방식)를 확정하고 그에 맞춰 수정한다. 현재 필드는 우리 설계안 기준.
- **영상 전달 방식 미확정** — 장치가 S3 등에 올리고 URL만 주는지, 서버로 업로드하는지에 따라 `video_url` 처리 방식이 달라진다.

## 변경 이력

### 2026-12-06 남은 일 한꺼번에 — 보안·신고·탈퇴·약관·앱 다듬기
- **보안.** 8080 닫음(보안 그룹 + 서버가 127.0.0.1 에서만 듣게) — 11/25 이후 실제 장치 요청은 전부 https 로 온 것을 접속 기록으로 확인한 뒤. SSH 허용 목록 정리(지난 IP 9개 삭제, 오늘 쓴 /32 두 개만). 그중 `118.235.0.0/16`(SKT 모바일 대역 6만여 개)은 누가 넣었나 CloudTrail 로 보니 10/22 첫 서버 세팅 때 휴대폰 핫스팟에서 우리가 넣은 것이었다. 로그인·가입 시도 제한(nginx, IP 당 분당 10번 → 429). 접속 기록에 실제 IP. AWS 루트 키 대신 IAM 사용자.
- **장치 키** `X-Device-Key`(키를 정한 장치만 확인, 지금은 모든 장치가 비어 있어 동작 변화 없음). `backend/migrations/2026-12-06_device_key.sql`.
- **신고 API** `POST/GET /api/reports`(`report` 패키지). 앱 "신고하기"가 기록을 남긴다. 되돌리면 기록도 삭제.
- **회원 탈퇴** `DELETE /api/auth/me`, **장치 등록 해제 시 그 장치의 이벤트·영상 삭제**(`EventCleanup`) — 약관을 쓰다가 "해제해도 기록이 남아 다음 주인에게 보인다"는 구멍을 발견해 같이 고쳤다.
- **이용약관·개인정보처리방침** `https://safewatch.co.kr/terms.html` — 영상 2주 보관·무시 즉시 파기, 수집 항목·보관 기간, 외부로 나가는 정보(AWS·푸시 서비스·카카오맵), 탈퇴 방법. 가입 화면과 앱 맨 아래에서 링크.
- **앱.** 판단 근거 소수 첫째 자리까지(`3.003133570428143 m/s` → `3 m/s`), 값이 null 인 근거는 숨김, 영상 위 "블러 미처리" 표시, 위치를 누르면 카카오맵(키 없이 링크), 안드로이드 앱 로그인 유지(`expo-secure-store` — 기기 보안 저장소), 영상 오류 때 서명된 주소를 화면에 띄우지 않음.
- **앱 푸시 준비 끝.** Expo 에 FCM V1 서비스 계정 키 등록(CLI), 새 APK 빌드.
- 검증: `DeviceTest` 5개(키 해시가 셸 `shasum` 과 같은지 포함, 전체 16개 통과). 로컬 8081 — 키 없음·틀린 키 401·맞는 키 201·클립도 401, DB 가 잘못된 해시 거절, 남의 이벤트 신고 404, 같은 이벤트 재신고 같은 기록, 되돌리면 기록 삭제, 해제 → 이벤트 0, 탈퇴 → 장치 주인 비고 이벤트 0·토큰 401. 헤드리스 크롬 13개 항목(가입 화면 약관 문구, 블러 표시, 반올림, null 숨김, 카카오맵 주소, 신고, 탈퇴 경고·탈퇴 후 소개 화면·토큰 삭제). 운영에서도 시험 장치·계정으로 같은 흐름 확인 후 삭제(실제 장치·이벤트 14건 그대로). 로그인 12번째부터 429 확인. 백업 `/opt/safewatch/backup-before-device-key-2026-12-06.sql`, `app.env.bak-2026-12-06`, `web-backup-2026-12-06`.

### 2026-11-30 (3) 장치 관리 정리 + 모바일 화면
- **장치 등록이 헷갈리던 문제.** 실제 장치는 `safewatch-dev-001` 한 대뿐이고 AI 가 같은 JSON(주의 40점)을 보내 "다 똑같아" 보였는데, 화면이 장치 번호(`AAAAAAAA`)만 보여주고 내 장치를 볼 곳이 없어 구분이 안 됐다. 또 아무 코드나 넣으면 빈 장치가 새로 생겼다.
  - 서버: 모르는 코드는 **404**(새로 만들지 않음), `DELETE /api/devices/{id}` 등록 해제(`Device.releaseFrom`). `DeviceTest` 4개.
  - 앱: 헤더 `DEVICES` → "내 장치" 카드(목록·해제·등록, 코드 위치 안내), 이벤트 카드·상세에 장치 이름.
- **모바일 화면.** 한글이 단어 중간에서 끊김("횡이 / 동") → `word-break: keep-all`. 아이폰 홈 화면 웹앱에서 화면이 상태 표시줄 밑까지 올라가던 설정(`viewport-fit=cover`, 반투명 상태 표시줄) 제거. 소개 문구 자연 줄바꿈("음주·난폭운전" 은 붙여서).
- 검증: 로컬 8081·EC2 에서 모르는 코드 404·남의 장치 409·남이 해제 404·해제 후 다른 계정 등록 200, 헤드리스 크롬 아이폰 크기(390×844) 화면 확인. 시험 계정 삭제, 실제 장치 주인 그대로.

### 2026-11-30 (2) 푸시 알림 — 웹앱(아이폰·안드로이드) 먼저
- **흐름**: 장치가 새 이벤트를 보냄(201) → 그 장치 주인의 "알림 받을 곳"마다 발송. 웹 = 웹 푸시(`WebPush`), 앱 = Expo 푸시 → FCM(`PushService`). 등급 **주의·높음만**, 재전송(200)은 안 보냄, `@Async` 라 장치 응답을 늦추지 않고 실패해도 업로드는 성공. 끝난 등록(404/410, `DeviceNotRegistered`)은 보내다가 지운다.
- **웹 푸시 직접 구현**: 대표 자바 라이브러리가 2021년 이후 관리되지 않아 JDK 암호 기능 + jjwt(ES256)로 RFC 8291(암호화)·8292(VAPID) 구현. **RFC 8291 부록 A 시험 벡터와 바이트 단위로 일치**(`WebPushTest`).
- **SSRF 방지**: 서버가 사용자가 준 주소로 직접 요청하므로 https + 알려진 푸시 서비스(구글·모질라·애플·MS)만 등록. 내부망·http·이름만 비슷한 주소는 400.
- 새 표 `push_subscriptions`(`backend/migrations/2026-11-30_push_subscriptions.sql`), 설정 `safewatch.push.vapid.*`.
- 앱(웹): 홈 화면 설치(`public/manifest.json`, 아이콘, `public/index.html`), 서비스 워커 `public/sw.js`, 헤더 `ALERT ON/OFF`(아이폰은 홈 화면에 추가해야 켜짐 — 안내 문구), 알림을 누르면 그 이벤트 상세, 로그아웃하면 이 기기 등록 삭제. 등록 직후 "알림이 켜졌습니다" 확인 알림(처음·주인 바뀔 때만).
- 검증: 등록 거절 7가지(내부망·http·키 없음·가짜 키·이상한 토큰·종류 오류 400, 토큰 없음 401), 실제 Expo 서버가 가짜 토큰을 `DeviceNotRegistered` 로 돌려줘 자동 삭제. 헤드리스 크롬으로 **실제 FCM 을 거쳐** 확인 알림·위험 알림("⚠ 주의 · 55점 / 사행 운전 · 차선 걸침 — 푸시 시험 차") 수신, 낮음·재전송은 알림 없음, 알림 주소로 상세 열림, 로그아웃 시 구독 삭제. 로컬 8081 → EC2 같은 시험 통과, 시험 데이터 삭제. 운영 VAPID 키는 서버 안에서 만들어 `app.env` 에(밖으로 꺼내지 않음). 백업 `backup-before-push-2026-11-30.sql`, 이전 jar `app.jar.prev`.

### 2026-11-30
- **로그인별 이벤트 관리 — 장치 등록.** `GET/POST /api/devices`(`DeviceController`), `Device.registerTo`(주인 없으면 가져오기·내 것이면 이름 변경·남의 것이면 거절). 이벤트 목록·상세·상태 변경은 내 장치 것만(남의 것은 404). 단위 테스트 `DeviceTest` 3개(전체 12개 통과).
- 운영 DB 변경분 `backend/migrations/2026-11-27_release_seed_devices.sql` — 시드 장치 2대의 주인(로그인 불가 시드 계정)을 비워 실제 계정이 앱에서 가져가게. 시드 파일도 같이.
- 앱: 장치가 없으면 목록에 "장치 등록" 카드, 헤더 `+ DEVICE` 로 추가 등록. 등록하면 그 장치의 지난 이벤트가 바로 보인다.
- 검증: 로컬 8081 사용자 둘로 18개 시나리오(남의 장치 409, 남의 이벤트 상세·PATCH 404, 장치용 이벤트 등록은 토큰 없이 201, 장치별로 이벤트 분리 등), 헤드리스 크롬으로 앱 흐름(등록 카드·409 문구·등록 즉시 표시·새로고침 유지). EC2 반영 후 시험 계정·시험 장치로 다시 확인(실제 장치는 건드리지 않음), 시험 데이터 삭제. 백업 `/opt/safewatch/backup-before-device-owner-2026-11-30.sql`.
- ⚠️ 반영 직후 실제 장치(`safewatch-dev-001`)는 주인이 없어 **아무에게도 이벤트가 안 보인다** → 앱에서 등록해야 보인다.

### 2026-11-24
- **실제 라즈베리파이 데이터 첫 수신.** HW(강섬희)가 `https://safewatch.co.kr` 로 실제 블랙박스 이벤트 8건 + 영상 클립 8개(15초, H.264, 240KB~20MB)를 보냄 — 이벤트 201, 클립 200, 실패 0. S3 저장 확인. 사이트에서 무시 1건 → 영상 즉시 파기(정책대로).
- **앱(웹) 버그 수정 — 영상이 재생되지 않음.** 원인 셋이 겹쳐 있었다. 파일·S3·재생 주소는 처음부터 정상(헤드리스 크롬 단독 재생 확인).
  1. 목록을 5초마다 받을 때마다 서버가 서명이 다른 새 임시 주소를 줘서, 재생기가 5초마다 처음부터 다시 불러옴 → 같은 파일(`?` 앞부분)이면 처음 주소를 계속 쓴다.
  2. 웹 재생기는 `play()` 를 화면에 붙은 영상 요소에만 전달하는데, 붙기 전에 불러서 웹에서는 자동재생이 한 번도 안 됐음 → 처음 준비됐을 때 한 번 재생.
  3. 영상 스타일이 위·아래·좌·우 0 뿐이라 브라우저가 `<video>` 를 원래 크기(1920x1080)로 그려 상자 밖으로 넘치고 **조작 막대가 잘려 조작 불가** → 너비·높이 100%.
- **앱(웹) 로그인 유지.** 토큰을 브라우저 저장소에도 둬서 새로고침해도 `/api/auth/me` 로 로그인을 이어간다(2시간 만료는 그대로, 로그아웃·401 이면 지움). 폰 앱은 여전히 메모리만.
- 검증: 헤드리스 크롬으로 실제 사이트에 로그인 → 이벤트 열기 → 15초 끝까지 끊김 없이 재생, 일시정지 후 되감아도 정지 유지, 새로고침 후 로그인 유지. 시험 계정 삭제. 서버·DB 는 변경 없음(웹 화면 파일만 교체, 이전 화면 `/opt/safewatch/web-backup-2026-11-24`).

### 2026-11-19
- **버그 수정 — https 전환 후 웹에서 가입·로그인 403.** nginx 가 https 를 풀어 http 로 넘기니 스프링이 자기를 `http://safewatch.co.kr` 로 알고, 브라우저의 `Origin: https://safewatch.co.kr` 을 다른 사이트로 봐서 `Invalid CORS request` 403. `server.forward-headers-strategy: native` 로 nginx 의 `X-Forwarded-Proto` 를 믿게 해 해결(내부 프록시가 붙인 헤더만 믿음 — 8080 으로 직접 꾸며 보내면 무시). curl 은 `Origin` 을 안 붙여서 https 검증 때 놓쳤다 → 브라우저 흐름은 `Origin` 을 붙여 시험한다.
- **인증 2단계 — 토큰 검사.** `JwtAuthFilter`(요청마다 Bearer 토큰 확인), `JwtProvider.parseUserId`, `GET /api/auth/me`. 이벤트 목록·상세·신고/무시는 이제 로그인 필요, 없거나 가짜·위조·만료 토큰이면 401. 장치용 `POST /api/events`·`PUT /api/events/clip` 은 그대로 열림. 앱은 401 을 받으면 로그인 화면으로. 단위 테스트 `JwtProviderTest` 4개(진짜 통과, 다른 열쇠·바꿔치기·만료 거절). 8081 에서 확인: 토큰 없음/가짜/위조 서명 401, 정상 200, `/me` 응답에 해시 없음, 장치용 두 곳은 가짜 토큰이 붙어도 통과, 오류 응답(404) 유지, CORS 사전 요청 200.
- **도메인·https: `https://safewatch.co.kr`.** 가비아에서 등록, A 레코드 → 고정 IP. Let's Encrypt 인증서(자동 갱신, 갱신 리허설 성공), http 는 https 로 자동 이동(IP 로 들어와도 도메인으로). nginx 업로드 제한 1MB → 50MB. https 로 8MB 클립 업로드 200 확인. 앱 기본 서버 주소도 도메인으로. 8080 은 HW 가 새 주소로 옮기면 닫는다.
- **고정 IP(Elastic IP) `13.124.88.158`.** 도메인·https 준비 1단계. 예전 주소 `3.34.130.6` 은 끊김. 앱 기본 서버 주소(`frontend/api.js`)도 변경. 도메인은 `safewatch.co.kr` 로 정함(구매 후 https 연결 예정).
- **영상 클립 업로드 (S3).** `PUT /api/events/clip` 추가, `ClipStorage`(S3 올리기·지우기·임시 재생 주소) 추가, AWS SDK `software.amazon.awssdk:s3` 2.57.0. `events.video_url` → `video_key`(S3 파일 이름), 운영 DB 변경분 `backend/migrations/2026-11-19_video_key.sql`. 파기(무시·2주) 때 S3 파일도 삭제 — 9,10주차에 남겨둔 "저장소가 정해지면 실제 파일 삭제" 과제 해결.
- 실제 S3 로 확인(로컬 8081): 업로드 200, 임시 주소로 내려받은 파일이 원본과 같은 크기, S3 에 암호화 저장, 재전송 200, 이벤트 없음 404, 모르는 장치 400, mp4 아님 415, 주소 만료 3600초, 서명 없이 직접 접근 403, **무시 → S3 파일 삭제**, **15일 전 이벤트 → 서버 기동 시 S3 파일 삭제**, 파기된·무시한 이벤트에 업로드 410. 시험 데이터·S3 파일 정리(버킷 0개).
- 단위 테스트 4개(파기했거나 2주 지난 이벤트는 영상을 받지 않음 추가).
- **EC2 반영.** 백업(`/opt/safewatch/backup-before-video-key-2026-11-19.sql`) → `2026-11-19_video_key.sql` → jar. EC2 에서 IAM 역할(`SafeWatchServerRole`)로 실제 S3 업로드 확인: 업로드 200, 임시 주소로 내려받은 파일 원본과 같은 크기, AES256, 서명 없이 403, 무시 → S3 파일 삭제, 파기 후 업로드 410. 시험 데이터 정리(시드 3건, 버킷 0개). nginx(80번)는 업로드 크기 기본 1MB 제한이 남아 있어 장치는 8080 으로 보낸다.

### 2026-11-02
- **이벤트 형식을 AI 파트 스키마로 변경.** `POST /api/events` 가 AI 이벤트 JSON(snake_case, 중첩)을 그대로 받는다. 위험 종류는 AI 확정안 5개(차선 걸침·사행·스웨빙·표류·속도 불규칙)로, 한 이벤트에 여러 개. 등급(`risk_level`), 판단 근거 수치(`indicators`), 자차 속도·방위각, 클립 정보, 모델 버전을 저장한다. 번호판(`plate_number`)은 AI·HW 모두 만들지 않아 뺐다.
- **id 는 서버가 매기고 중복 판별은 (장치, event_key)** — AI 번호는 장치끼리 겹칠 수 있어서.
- **`devices.code`(장치 이름) 추가** — AI 의 `device_id` 는 `safewatch-dev-001` 같은 이름이라 이 칸으로 장치를 찾는다. `Device` 엔티티·`DeviceRepository` 추가.
- 돌고 있는 DB 용 변경분 `backend/migrations/2026-11-02_ai_event_schema.sql`. **events·reports 를 지우고 새로 만든다**(옛 형식은 옮길 수 없고 전부 테스트 데이터). 시드 3건은 새 형식으로 다시 넣는다.
- 8081 에서 확인: AI 더미 생성기 JSON 3건 그대로 201, 재전송 200, 같은 event_id 를 다른 장치가 보내면 따로 201, 등록 안 된 장치 400, 옛 위험 종류(`drunk_suspect`) 400, 위치·클립 없는 JSON 201, 무시(PATCH) 정상. 테스트 데이터 정리.
- ⚠️ HW 의 `edge/upload/sender.py` 는 옛 형식으로 변환해 보내므로 **이제 400** 을 받는다. 변환 없이 AI JSON 을 그대로 보내도록 바꿔야 한다. `device/send_events.py`, `frontend/dev-console` 도 옛 형식.

### 2026-10-26
- **영상 보관·파기.** 무시하면 즉시, 그 외에는 받은 지 2주 뒤 자동으로 영상 주소를 지운다. `events.video_deleted_at` 칸 추가, `VideoRetentionJob` 추가, 응답에 `videoExpiresAt`·`videoDeletedAt` 추가. 규칙을 확인하는 단위 테스트 `EventVideoRetentionTest` 추가.
- 돌고 있는 DB 용 변경분은 `backend/migrations/2026-10-26_video_deleted_at.sql`. 새 jar 를 올리기 **전에** 먼저 실행해야 한다(칸이 없으면 새 서버가 조회할 때 오류).
- 8081 에서 확인: 15일 전에 받은 신고 이벤트가 서버 기동 시 파기됐고, `reviewed` 로 바꾸자 즉시 파기됐다. 로컬 DB 의 9월 시드 3건도 2주가 지나 함께 파기됐다(영상 주소가 원래 가짜라 영향 없음).

### 2026-09-29
- **장치 → 서버 전송 경로 확인 (네트워크 너머).** 지금까지는 전부 `localhost` 안에서만 돌았다. `device/send_events.py` 를 만들어 LAN 주소로 전송하는 것을 확인했고, 휴대폰 브라우저로도 서버에 닿는 것을 확인했다.
- **통신 단절 복구 검증.** 서버를 내린 16초 동안 4건이 쌓였고, 서버를 다시 올리자 감지 순서대로 한꺼번에 전송돼 하나도 잃지 않았다.
- 한계 확인: 노트북 IP 는 공유기가 다시 나눠주면 바뀐다(실제로 작업 중 `172.21.35.104` → `172.21.98.163` 로 바뀌었다). 주소를 고정하려면 서버를 AWS 로 올려야 한다.

### 2026-09-15
- **인증 1-A 완료 — 회원가입.** Spring Security 도입(`spring-boot-starter-security`), `User` 엔티티와 `UserRepository`, `SignupRequest`/`UserResponse` DTO, `AuthController.signup`, `SecurityConfig` 추가. 비밀번호는 BCrypt 해시로 저장하고 응답에는 해시를 담지 않는다.
- **버그 수정 — 404·409 가 403 으로 나가던 문제.** Spring Security 를 넣으면서 오류 응답용 내부 요청(`DispatcherType.ERROR`)이 막혀 생긴 문제였다. `SecurityConfig` 에 해당 디스패치를 허용하는 한 줄을 추가.
- **오류 사유 문구 누락 수정.** `ApiExceptionHandler` 에 `ResponseStatusException` 처리를 추가해, 상태 코드만 나가던 응답에 사유(`detail`)가 함께 담기도록 했다.
- DB 컨테이너가 멈춰 있어 재시작. 볼륨이 남아 있어 데이터는 그대로였다.

### 2026-09-10
- **`user_fcm_tokens` 테이블 추가.** 푸시 알림을 보낼 폰 주소를 저장한다. users 에 컬럼 하나로 두지 않고 1:N 별도 테이블로 만든 이유는 한 사람이 폰을 두 대 쓰거나 바꿀 수 있기 때문이다. 돌고 있는 DB 에 직접 적용하고 `schema.sql` 과 `docker/initdb/01-schema.sql` 도 같이 고쳤다. 임시 DB 에 파일만으로 스키마를 세워 실제 DB 와 일치하는 것을 확인했다. 시드 데이터는 그대로.
- **응답 DTO 분리.** 컨트롤러가 `Event` 엔티티 대신 `EventResponse` 를 돌려주도록 바꿨다. 엔티티는 DB 저장용, DTO 는 응답용으로 역할을 나눈 것이다. 응답 JSON 필드는 이전과 동일하게 유지했으므로 앱 영향은 없다. 요청 쪽은 이미 `EventCreateRequest` 로 분리돼 있었고, 이번에 응답 쪽 대칭을 맞췄다.
- **`PATCH /api/events/{id}` 구현.** 신고/무시 상태 변경. 이로써 이벤트 API 4개가 모두 완성됐다. 엔티티에 세터를 열지 않고 `changeStatus()` 만 두어 status 외의 값은 바뀔 수 없게 했다.
- **`POST /api/events` 구현.** 장치가 보낸 감지 결과를 등록한다. 요청 DTO(`EventCreateRequest`)에 DB CHECK 제약과 같은 검증 규칙을 걸어 잘못된 요청이 500 대신 400 으로 나가게 했다. 같은 id 재전송은 중복 생성 없이 200 으로 응답한다.
- `GET /api/events/{id}` 상세 조회, 목록 `since` 증분 조회, 목록 최신순 정렬 추가.
- `ApiExceptionHandler` 추가 — 검증 실패와 DB 제약조건 위반을 400 으로 변환.
- Event 엔티티에 생성용 생성자 추가. `receivedAt`/`status`/`createdAt` 처럼 서버가 정하는 값을 한곳에서 채운다.
- `GET /api/events` 404 해결. 원인은 코드가 아니라 **서버 재시작 누락**이었다. 8080에서 돌던 프로세스가 9월 8일 빌드라 그날 작성한 event 패키지가 반영된 적이 없었다. 재빌드 후 정상 동작 확인(시드 3건 반환).
- **URL 규칙 통일.** 이벤트만 `/api/events` 이고 인증·장치·신고는 접두사가 없어 규칙이 갈라져 있었다. `config/WebConfig.java` 를 추가해 `@RestController` 전체에 `/api` 를 자동으로 붙이도록 하고, `EventController` 의 `@RequestMapping` 을 `/events` 로 줄였다. 최종 주소는 `/api/events` 로 동일하며 앱 영향 없음.

### 2026-09-09 (1·2주차 마무리)
- Event 엔티티, EventRepository, EventController 작성.

### 1·2주차
- 데이터 흐름 설계, DB 4개 테이블 설계·생성, API 명세 12개 작성, MVP 범위와 기술 스택 확정.
- Docker PostgreSQL 구축, Spring Boot 프로젝트 생성, 서버–DB 연결 성공.
- 트러블슈팅: Code Runner 대신 Gradle 사용, Java 17→21, 빈 `application.yml` 채움, brew/Docker PostgreSQL 5432 포트 충돌 해결.

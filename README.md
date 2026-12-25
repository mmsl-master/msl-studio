# MSL STUDIO — Web · Backend · Google Play Compliance

> **MSL (MSL Studio)** — **1단계 게임 우선 런칭(`피시로얄 / Fish Royale`, `일당백 / Defence`) → 2단계 아이교육용 앱 런칭(`QuizWord`, `QuizMath`, `로지키즈`)** 로드맵 기반 통합 웹 쇼케이스, Kotlin + Spring Boot 3.4 백엔드 API, Google Play 2트랙 컴플라이언스 패키지입니다.

## 1. 등록 앱 라인업 (5종 · 런칭 순서)

| 단계 | App ID | 앱 이름 | Android 패키지 | 트랙 | 개인정보처리방침 (Zero-JS) |
|---|---|---|---|---|---|
| 1단계 (게임) | `fishroyale` | 피시로얄 (Fish Royale) | `com.msl.studio.fishroyale` | Track A (13세 이상 게임) | `/apps/fishroyale/privacy.html` |
| 1단계 (게임) | `defence` | 일당백 (Defence) | `com.redev.ildangbaek` | Track A (13세 이상 게임) | `/apps/defence/privacy.html` |
| 2단계 (교육) | `quizword` | QuizWord (어린이 낱말 퀴즈) | `com.quizword.app` | Track B (Kids / 가족 정책) | `/apps/quizword/privacy.html` |
| 2단계 (교육) | `quizmath` | QuizMath (어린이 수학 퀴즈) | `com.quizmath.app` | Track B (Kids / 가족 정책) | `/apps/quizmath/privacy.html` |
| 2단계 (교육) | `logikids` | 로지키즈 (LogicKids) | `com.redev.logickids` | Track B (Kids / 가족 정책) | `/apps/logikids/privacy.html` |

---

## 2. 디렉터리 구조

```text
msl-studio/
├── frontend/                        # Cloudflare Pages 정적/인터랙티브 웹 (빌드 불필요)
│   ├── index.html                   # 3D 클레이 쇼케이스 + 실제 앱 스크린샷 4종 + 문의 폼
│   ├── admin.html                   # 운영 콘솔 (X-Admin-Key: 버전/점검 제어, 문의/삭제 처리)
│   ├── delete-account.html          # Google Play 필수 계정·데이터 삭제 요청 페이지
│   ├── apps/{quizmath,quizword,logikids,defence}/privacy.html
│   ├── data/apps.json               # 앱 카탈로그 (신규 앱 확장 스키마)
│   ├── js/{config.js,main.js}       # 로컬/프로덕션 API 자동 분기 및 UI 인터랙션
│   ├── app-ads.txt                  # AdMob 인증 파일
│   └── .well-known/assetlinks.json  # Android App Links (4개 패키지 등록)
├── backend/
│   ├── docker-compose.yml           # OCI 운영용 (Caddy + Spring Boot API + PostgreSQL 16)
│   ├── docker-compose.local.yml     # 로컬 개발용 PostgreSQL 16 (127.0.0.1:5432)
│   ├── .env.example                 # 환경변수 템플릿
│   ├── caddy/Caddyfile              # 자동 HTTPS + 보안 헤더
│   ├── db/schema.sql                # 멀티앱 PostgreSQL DDL + 4종 앱 시드 데이터
│   ├── scripts/backup-postgres-r2.sh# 암호화 pg_dump -> Cloudflare R2 + 텔레그램 알림
│   └── api/                         # Kotlin + Spring Boot 3.4 API 서버
├── docs/                            # OCI 0원 운영, Google Play 2트랙 심사, API 명세
└── android-snippets/                # 안드로이드 공통 Kotlin 스니펫 (Kids AdMob, ParentalGate 등)
```

---

## 3. 백엔드 API 엔드포인트 요약

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| `GET` | `/actuator/health` | 없음 | 헬스체크 |
| `GET` | `/v1/apps` | 없음 | 등록 앱 공개 목록 |
| `GET` | `/v1/app/bootstrap?appId=&versionCode=` | 없음 | 강제/권장 업데이트, 점검 모드, 동적 Config |
| `POST` | `/v1/auth/challenge` | 없음 | Play Integrity 1회용 `nonce` 발급 (180초) |
| `POST` | `/v1/auth/verify-integrity` | Nonce | Play Integrity 4중 교차 검증 후 단기 JWT 발급 (30분) |
| `POST` | `/v1/ai/proxy` | Bearer JWT | Gemini API 프록시 + 일일 쿼터 원자적 차감 (`429`) |
| `GET` | `/v1/ai/quota` | Bearer JWT | 금일 AI 쿼터 잔여량 조회 |
| `POST` | `/v1/billing/verify` | Bearer JWT | Google Play Billing 영수증 검증 + `entitlements` 갱신 |
| `GET` | `/v1/billing/entitlements` | Bearer JWT | 보유 결제/구독 권한 조회 |
| `POST` | `/v1/webhooks/google-play` | Pub/Sub Token/OIDC | Google Play RTDN 웹훅 멱등 처리 (환불/취소 동기화) |
| `POST` | `/v1/inquiries` | Turnstile(선택) | 고객/보호자 문의 접수 + 텔레그램 알림 |
| `POST` | `/v1/deletion-requests` | Turnstile(선택) | 계정·데이터 삭제 요청 접수 + 텔레그램 알림 |
| `GET/PUT/PATCH` | `/v1/admin/**` | `X-Admin-Key` | 대시보드 요약, 앱 설정 수정, 문의/삭제 요청 처리 |

---

## 4. 로컬 개발 및 실행 방법

### ① 백엔드 테스트 실행 (H2 인메모리 DB)
```bash
cd backend/api
./gradlew test
```

### ② 로컬 풀스택 실행 (PostgreSQL 16 + Spring Boot + Frontend)
1. 로컬 PostgreSQL 16 기동:
```bash
cd backend
docker compose -f docker-compose.local.yml up -d
```
2. Spring Boot API 기동 (로컬 개발용 목업 모드 활성화 예시):
```bash
cd backend/api
MSL_DEV_ALLOW_MOCK_INTEGRITY=true \
MSL_DEV_ALLOW_MOCK_BILLING=true \
MSL_DEV_ALLOW_MOCK_AI=true \
./gradlew bootRun
```
3. 프론트엔드 정적 서버 실행:
```bash
cd frontend
python3 -m http.server 3000
```
- 쇼케이스 홈: `http://localhost:3000`
- 계정 삭제 페이지: `http://localhost:3000/delete-account.html`
- 운영 콘솔: `http://localhost:3000/admin.html` (기본 개발 키: `dev-msl-admin-key-change-me`)

---

## 5. OCI 프로덕션 배포

```bash
cd backend
cp .env.example .env
# .env에 DB 비밀번호, JWT_SECRET, ADMIN_API_KEY, Turnstile/Telegram/R2 키 입력
docker compose up -d --build
```
프론트엔드는 Cloudflare Pages에 연결하여 Build output directory를 `frontend`로 지정하면 무료로 배포됩니다.

---

## 6. 신규 앱 추가 방법 (5~10종 확장)
1. `frontend/data/apps.json`에 신규 앱 항목 1건 추가 + `frontend/apps/<slug>/privacy.html` 추가
2. `frontend/.well-known/assetlinks.json`에 패키지명 및 SHA-256 지문 추가
3. 운영 콘솔(`admin.html`) 또는 `PUT /v1/admin/apps/<slug>`로 DB에 앱 등록 (서버 재배포 불필요)

# 03. 백엔드 API 명세 & 앱 유효성 검증 파이프라인

## 1. 엔드포인트 전체 목록 (`https://api.msl-studio.com`)

| 메서드 | 경로 | 인증 | 용도 |
|---|---|---|---|
| `GET` | `/actuator/health` | 없음 | 헬스체크 (Caddy / 모니터링) |
| `GET` | `/v1/app/bootstrap` | 앱 쿼리 | 앱 최소 버전 확인(강제 업데이트), 점검 모드, 동적 설정(Feature Flags) 반환 |
| `POST` | `/v1/auth/challenge` | 없음 | Play Integrity 검증용 1회용 `nonce` 발급 (TTL 180초) |
| `POST` | `/v1/auth/verify-integrity` | Nonce | Play Integrity 토큰 복호화·검증 후 단기 **Access JWT (30분)** 발급 |
| `POST` | `/v1/ai/proxy` | Bearer JWT | Gemini 등 외부 유료 API 중계 + 사용자/기기 일일 쿼터 차감 (`429` 차단) |
| `POST` | `/v1/billing/verify` | Bearer JWT | Play Billing `purchaseToken` 서버 검증 후 `entitlements` 갱신 |
| `POST` | `/v1/webhooks/google-play` | Pub/Sub OIDC | Google Play RTDN (구독 갱신/취소/환불) 비동기 동기화 |
| `POST` | `/v1/inquiries` | Turnstile | 홈페이지 고객지원/보호자 문의 접수 → DB 적재 + 텔레그램 알림 |
| `POST` | `/v1/deletion-requests` | Turnstile | 홈페이지 계정/데이터 삭제 요청 접수 → 인증 후 파기 처리 |

---

## 2. 앱 부트스트랩 (`GET /v1/app/bootstrap`)

### Request
```http
GET /v1/app/bootstrap?appId=quizmath&versionCode=2
```

### Response (200 OK)
```json
{
  "appId": "quizmath",
  "forceUpdate": false,
  "recommendedUpdate": false,
  "latestVersionCode": 2,
  "minSupportedVersionCode": 1,
  "maintenanceMode": false,
  "maintenanceMessage": null,
  "storeUrl": "https://play.google.com/store/apps/details?id=com.quizmath.app",
  "config": {
    "kidsModeLocked": true,
    "adEnabled": true,
    "adRating": "G",
    "dailyAiQuota": 20,
    "versionName": "1.1.0"
  }
}
```

---

## 3. Google Play Integrity API + 단기 JWT 검증 시퀀스

매 요청마다 Play Integrity를 호출하면 레이턴시와 할당량 문제가 생기므로 **1회 검증 → 단기 JWT 세션** 패턴을 사용합니다.

```text
[Android App]                          [OCI API Server]                   [Google Play Integrity]
     │                                        │                                      │
     │── 1. POST /v1/auth/challenge ─────────▶│                                      │
     │   (appId, deviceHash)                  │── Cryptographic Nonce 생성 & 저장    │
     │◀─ 2. { nonce, expiresIn: 180 } ────────│                                      │
     │                                        │                                      │
     │── 3. requestIntegrityToken(nonce) ───────────────────────────────────────────▶│
     │◀─ 4. integrityToken (암호화 JWE) ─────────────────────────────────────────────│
     │                                        │                                      │
     │── 5. POST /v1/auth/verify-integrity ──▶│                                      │
     │   (appId, deviceHash, integrityToken)  │── 6. decryptIntegrityToken ─────────▶│
     │                                        │◀─ 7. Verdict Payload ────────────────│
     │                                        │                                      │
     │                                        │   [서버 4중 교차 검증]               │
     │                                        │   1) nonce 일치 & 미사용(1회 소각)   │
     │                                        │   2) appRecognition == PLAY_RECOGNIZED
     │                                        │   3) packageName & certSha256 일치   │
     │                                        │   4) deviceVerdict >= MEETS_DEVICE   │
     │                                        │                                      │
     │◀─ 8. { accessToken(JWT, 30m) } ────────│                                      │
     │                                        │                                      │
     │── 9. POST /v1/ai/proxy (Bearer JWT) ──▶│── JWT 서명 확인 + usage_quotas 차감  │
```

### 유료 AI API 비용 방어선
- APK 내에 외부 API 키(Gemini 등)를 절대 하드코딩하지 않습니다.
- `usage_quotas` 테이블에서 `(app_id, subject_id, period_date)` 단위로 원자적 카운터 증가(`INSERT ... ON CONFLICT DO UPDATE`)를 수행하고, 일일 상한 초과 시 즉시 `429 Too Many Requests`를 반환합니다.
- 전체 서비스의 일일 총 호출량이 설정된 안전 임계치에 도달하면 텔레그램 봇으로 즉시 경고를 전송합니다.

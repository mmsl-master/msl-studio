# 01. 전체 아키텍처 & 오라클 클라우드(OCI) 0원 운영 가이드

## 1. 3계층 분리 아키텍처

```text
[Mobile Apps (10종)] ──┐
                       ├──(HTTPS/WAF)──▶ [Cloudflare Proxy]
[Web Browser / 심사관] ─┘                     │
                                    ┌────────┴────────┐
                                    ▼                 ▼
                      [Cloudflare Pages ($0)]   [OCI Seoul Ampere A1 ($0)]
                       - www.msl-studio.com      - api.msl-studio.com
                       - 3D Interactive MVP      - Caddy (Auto TLS)
                       - Zero-JS Privacy Pages   - Kotlin/JVM Modular Monolith
                       - /app-ads.txt            - PostgreSQL 16 (내부 전용)
                       - /.well-known/...             │
                                                      ▼ (매일 암호화 pg_dump)
                                              [Cloudflare R2 ($0 / 10GB)]
                                                      │
                                                      ▼ (장애·문의·쿼터 알림)
                                               [Telegram Bot Webhook]
```

### 핵심 설계 원칙
1. **DB 직접 접근 원천 차단**: 모바일 앱과 웹 프론트엔드 모두 PostgreSQL에 직접 붙지 않고 반드시 `api` 게이트웨이를 경유합니다.
2. **장애 격리**: OCI 서버가 OS 패치나 점검으로 중단되어도 `www` 홈페이지와 구글 플레이 심사 필수 페이지(`/privacy`, `/app-ads.txt`)는 Cloudflare Pages에서 100% 무중단 유지됩니다.
3. **단일 코드베이스(모듈러 모놀리스)**: 앱이 10개여도 백엔드를 마이크로서비스로 쪼개지 않고, 단일 API 서버 + 단일 PostgreSQL(`app_id` 멀티테넌트 컬럼)로 유지해 운영·디버깅 복잡도를 최소화합니다.

---

## 2. OCI Always Free 최신 스펙 및 PAYG 0원 가드레일

### Always Free 한도 (2026년 6월 개정 기준)
- **Ampere A1 (ARM64)**: 총 **2 OCPU / 12 GB RAM** (월 1,500 OCPU시간, 9,000 GB시간)
  - 권장 배치: `2 OCPU / 12 GB` 1대에 Caddy + API + PostgreSQL 통합 구동 (또는 `1 OCPU / 6 GB` × 2대 분리)
- **블록 볼륨**: 총 200 GB (부트 볼륨 50 GB 포함)
- **아웃바운드 트래픽**: 월 **10 TB 무료**
- **AMD E2.1.Micro**: 1/8 OCPU / 1 GB RAM × 2대 (선택적으로 모니터링/점프 호스트 활용 가능)

### 상용 운영 전 반드시 해야 할 4가지
1. **홈 리전 = 서울(ap-seoul-1) 필수 선택**
   - 춘천 리전은 Ampere A1 생성이 불가하며, 홈 리전은 가입 후 변경할 수 없습니다.
2. **체험판 기간 내 한도 초과 금지**
   - 30일 무료 크레딧 중 A1 합계를 `2 OCPU / 12 GB` 초과하거나 Object Storage를 `20 GB` 초과 생성하면, 체험판 종료 시 초과분만이 아니라 A1/스토리지가 전량 삭제될 수 있습니다.
3. **종량제(Pay As You Go, PAYG) 계정 업그레이드**
   - Always Free 계정은 7일간 CPU/네트워크/메모리 사용률이 모두 20% 미만이면 유휴 인스턴스로 회수되거나 예고 없이 정지될 수 있습니다.
   - PAYG로 전환해도 Always Free 한도 내 리소스는 **$0**이며, 유휴 회수 제외 및 A1 용량 확보("Out of host capacity") 성공률이 크게 올라갑니다.
4. **과금 방지 안전장치 설정 (PAYG 전환 직후 필수)**
   - **Billing & Cost Management → Budgets**: 월 예산 `₩1,000` (또는 `$1`) 설정, 50% / 80% / 100% 도달 시 이메일 알림 활성화.
   - **Governance → Quotas**: 불필요한 GPU·고성능 인스턴스 쿼터를 `zero`로 제한하는 정책 설정 가능.
   - **외부 자동 백업**: `backend/scripts/backup-postgres-r2.sh`를 크론에 등록해 오라클 계정 이슈 시에도 10분 내 타사 VPS로 복구 가능한 상태 유지.

---

## 3. OCI 방화벽 & OS 기본 보안 체크리스트

1. **VCN Security List (Ingress Rules)**
   - `TCP 80`, `TCP 443`: 허용 (Cloudflare IP 대역만 허용하면 더욱 안전)
   - `TCP 22` (SSH): 본인 고정 IP 또는 Cloudflare Tunnel/Tailscale로 제한
   - `TCP 5432` (PostgreSQL): **절대 외부 개방 금지** (Docker 내부 네트워크 전용)
2. **Ubuntu 방화벽 (iptables / ufw)**
   - OCI 기본 Ubuntu 이미지는 iptables가 80/443을 막고 있으므로 다음을 허용:
   ```bash
   sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 80 -j ACCEPT
   sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 443 -j ACCEPT
   sudo netfilter-persistent save
   ```
3. **자동 보안 업데이트**: `unattended-upgrades` 활성화.

---

## 4. Cloudflare DNS · 공식 이메일 · Google Search Console 세팅

### DNS 레코드 예시 (`msl-studio.com` 기준)
| 타입 | 이름 | 대상 | 프록시 |
|---|---|---|---|
| CNAME | `@` / `www` | `<project>.pages.dev` | Proxied (주황 구름) |
| A | `api` | `<OCI 공인 IP>` | Proxied (주황 구름, SSL Full Strict) |
| TXT | `@` | `google-site-verification=...` | DNS Only |

### 공식 조직 이메일 0원 세팅 (Google Play 조직 계정 필수)
1. Cloudflare → **Email → Email Routing** 활성화 (MX, SPF 레코드 자동 추가).
2. `support@msl-studio.com`, `privacy@msl-studio.com` → 개인 Gmail로 수신 포워딩 설정.
3. 발신이 필요할 경우 Resend 무료 티어(월 3,000건) 또는 Gmail SMTP 별칭으로 연결.

### Google Search Console 소유권 인증 (조직 계정 개통용)
1. Search Console 접속 → **도메인 속성** 추가 (`msl-studio.com`).
2. 발급된 TXT 레코드를 Cloudflare DNS에 추가 후 인증 완료.
3. Play Console 조직 계정 인증 화면에서 동일한 Google 계정으로 웹사이트 소유권 연동.

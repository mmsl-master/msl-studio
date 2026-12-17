# 02. Google Play 조직 계정 & 10개 앱 2트랙(게임/유아용) 심사 전략

## 1. 절대 금지 사항: 유아용 앱의 일반 앱 위장 배포
유아용 UI·캐릭터·학습 콘텐츠를 가진 앱을 13세 이상 일반 앱으로 올려 일반 맞춤형 광고를 붙이면:
- 자동화 스캔 및 심사관 수동 검수에서 **타겟층 불일치(Target Audience Mismatch)**로 반려되거나 "아동용으로 설계되지 않음" 경고가 부착됩니다.
- 정책 위반 누적 또는 **정책 우회(Policy Circumvention)** 판정 시 **앱 10개가 모두 묶인 사업자 개발자 계정 전체가 영구 정지**될 위험이 있습니다.
- 유아용 앱에도 **Google AdMob(가족 정책 공식 인증 SDK)**을 사용하면 합법적으로 광고 게재가 가능합니다.

---

## 2. 10개 앱 포트폴리오 2트랙 운영 기준

| 항목 | Track A: 일반 게임 (13세 이상) | Track B: 유아용 앱 (13세 미만 포함) |
|---|---|---|
| **타겟 연령** | 13세 이상 또는 16/18세 이상 | 5세 이하 / 6~8세 (또는 전체 연령) |
| **스토어 비주얼** | 유아풍 동화 캐릭터/스크린샷 사용 자제 (오탐 방지) | 가족 정책 기준 준수, 명확한 보호자 안내 |
| **광고 SDK** | AdMob 기본 (맞춤형 광고 가능) | **AdMob 아동용 모드 강제** (`TAG_FOR_CHILD_DIRECTED_TREATMENT_TRUE` + `MAX_AD_CONTENT_RATING_G`) |
| **`AD_ID` 권한** | 사용 가능 | **아동 전용 앱은 매니페스트에서 제거 필수** (`tools:node="remove"`) |
| **개인정보처리방침** | `/apps/{slug}/privacy.html` (광고/결제 항목 명시) | `/apps/{slug}/privacy.html` (COPPA/아동 보호·비식별 처리 명시) |
| **외부 링크 & 결제** | 일반 UX | **부모 보호 게이트(Parental Gate)** 뒤에 배치 필수 |
| **핵심 수익 전략** | 전면·보상형 광고(높은 eCPM) + 인앱 결제 | 비방해형 G등급 배너/전면 광고 + **광고 제거 1회 결제(높은 전환율)** |

---

## 3. 유아용 앱(Track B) 심사 반려 TOP 8 사전 체크리스트

1. **AdMob 아동용 플래그 누락**: `MobileAds.initialize()` 호출 **이전**에 반드시 `RequestConfiguration` 설정을 적용해야 합니다. (`android-snippets/KidsAdMobManager.kt` 참고)
2. **미인증 SDK 포함**: 가족 정책 인증 목록에 없는 서드파티 분석/크래시/광고 SDK를 제거하세요.
3. **`AD_ID` 권한 자동 병합 누락**: Google Play Services 라이브러리가 자동으로 `com.google.android.gms.permission.AD_ID`를 병합하므로, 아동 전용 앱은 `AndroidManifest.xml`에서 명시적으로 제거해야 합니다. (`android-snippets/AndroidManifest-kids-snippet.xml` 참고)
4. **광고 배치 위반**:
   - 앱 실행 직후 전면 광고 노출 금지
   - 플레이 버튼과 배너 광고가 겹쳐 오클릭을 유발하는 배치 금지
   - 5초 내 명확한 닫기(X) 버튼 표시 확인
5. **부모 게이트 없는 외부 링크**: 개인정보처리방침, 회사 홈페이지, 스토어 평가 링크, 결제 버튼은 반드시 성인만 풀 수 있는 부모 게이트 뒤에 두세요. (`android-snippets/ParentalGateDialog.kt` 참고)
6. **외부 링크 도착 페이지 오염**: 유아용 앱에서 열리는 웹 링크는 메인 페이지(`/`)가 아니라 **광고·추적 스크립트가 전혀 없는 단일 목적 페이지(`/apps/{slug}/privacy.html`)**로 직결하세요.
7. **데이터 보안(Data Safety) 불일치**: Play Console에 입력한 수집 데이터 항목과 `privacy.html` 본문 내용이 100% 일치해야 합니다.
8. **계정 삭제 URL 누락**: 앱 내 회원가입/계정 기능이 있다면 `/delete-account.html`을 Play Console에 반드시 등록하세요. (계정 기능이 없는 오프라인/비로그인 앱은 미대상)

---

## 4. Google Play 조직 계정(D-U-N-S) 필수 점검 항목

- [ ] 사업자 영문 상호 및 주소가 D-U-N-S 등록 정보와 정확히 일치하는가?
- [ ] 공식 조직 도메인 이메일(`support@도메인`) 수신 테스트를 완료했는가?
- [ ] Google Search Console에서 조직 웹사이트 도메인 소유권 인증을 완료했는가?
- [ ] `https://도메인/app-ads.txt`가 200 OK로 정상 응답하는가?
- [ ] `https://도메인/apps/{slug}/privacy.html`이 로그인·지역 제한·JS 에러 없이 즉시 열리는가?

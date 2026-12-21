# 까공 프론트엔드

현재 배포본에 해당하는 HTML, CSS, JavaScript(ES 모듈)와 에셋을 담은 프로젝트입니다. 3D 카페·마이룸, 타이머, 할 일, 내 정보·손님 공책, 메뉴판, 운영 콘솔과 한국어·영어 UI가 들어 있습니다.

- 기준 배포본 244, 서비스 버전 1.0.0
- 원본 소스 커밋 `55806b3eb1821debc3b0871fc942f6bc02b69979`

## 로컬에서 실행

Node.js 20 이상에서 프로젝트 폴더를 열고 실행합니다.

```powershell
npm.cmd run dev
```

브라우저에서 `http://127.0.0.1:4173/`을 엽니다. 운영 콘솔은 `http://127.0.0.1:4173/admin/`에 있습니다. 프론트 포트는 `npm.cmd run dev -- 4174`처럼 지정할 수 있습니다.

다른 기기에서 접속할 때는 `npm.cmd run dev -- 4174 --host 0.0.0.0`으로 실행하고 브라우저에서 서버 IP와 프론트 포트 `4174`를 사용하세요. 외부 주소에서 게스트·운영자 로그인까지 사용하려면 HTTPS로 제공하세요.

개발 서버는 기본적으로 `http://127.0.0.1:8080`으로 API와 WebSocket을 전달합니다. 백엔드 주소를 바꾸려면 실행 전에 PowerShell에서 `$env:KKAGONG_API_ORIGIN = 'http://127.0.0.1:8081'`처럼 설정하세요. 백엔드 없이 마이룸과 운영 콘솔 시연 데이터를 둘러보려면 `KKAGONG_API_ORIGIN`을 `off`로 설정하고 개발 서버를 실행하세요.

브라우저가 개발 서버에 직접 접속하면 개발 서버는 연결 상대의 IP를 `X-Forwarded-For`로 전달합니다. Spring Boot에서 이 값을 읽으려면 실행 환경의 `KKAGONG_NETWORK_TRUSTED_PROXIES`에 백엔드가 보는 프록시 IP만 지정하세요. 같은 장비에서 기본 API 주소를 사용한다면 백엔드를 시작하는 PowerShell에서 `$env:KKAGONG_NETWORK_TRUSTED_PROXIES = '127.0.0.1'`로 설정합니다.

`npm.cmd run dev`는 개발 프록시용 `dist/`를 만듭니다. `src/`를 수정한 뒤 개발 서버를 다시 시작하고 브라우저를 새로고침하면 변경이 반영됩니다. 배포할 때는 아래 백엔드 연결 설정에 맞춰 다시 빌드하세요.

## 프로젝트 구성

| 경로 | 내용 |
| --- | --- |
| `src/index.html`, `src/app.js` | 사용자 화면 및 진입점 |
| `src/scene.js`, `src/cafe-map.js`, `src/my-room.js` | 카페·마이룸과 캐릭터 렌더링 |
| `src/timer.js`, `src/focus-history.js`, `src/task-list.js` | 타이머, 집중 이력, 할 일 |
| `src/profile-notebook.js`, `src/profile-focus-calendar.js`, `src/guest-notebook.js` | 내 정보, 차트와 달력, 손님 공책 |
| `src/presence.js` | 공동 카페 실시간 연결, 좌석, 손님 조회, 신고 |
| `src/localization.js`, `src/english.js` | 언어 설정 및 번역 |
| `src/admin/` | 운영 콘솔, 운영 API와 시연 데이터 |
| `src/assets/`, `src/vendor/` | 이미지, 스프라이트, 폰트, 음원, Three.js 및 라이선스 |
| `src/app-design.md` | 기존 도트 스타일과 화면 제작 지침 |

## 백엔드 연결

`npm.cmd run build`로 만든 `dist/`를 HTTPS 정적 호스트에 배치합니다. 사용자 화면과 `/admin/`은 `https://api.kkagong.kro.kr/api/v1/`을 사용하며, 실시간 기능은 `wss://api.kkagong.kro.kr/ws-stomp`에 연결합니다.

API의 CORS에 실제 프런트 오리진과 자격 증명 전송을 허용하고, JSON 요청과 운영자 CSRF 헤더의 `OPTIONS` 프리플라이트를 처리하세요. Spring의 `/ws-stomp`에도 프런트 오리진을 허용하고 프록시에서 WebSocket 업그레이드를 전달하세요. 현재 게스트·운영자 인증 쿠키는 `SameSite=Lax`이므로 직접 연결하는 프런트와 API는 같은 사이트의 HTTPS 주소로 운영하세요.

기존 프런트 호스트에서 발급한 게스트 쿠키를 계속 사용하려면 같은 오리진에서 프록시를 운영하세요. `npm.cmd run build -- --same-origin`으로 빌드하고, 프런트 호스트에서 `/api/v1/`과 `/ws-stomp`를 새 API 백엔드로 전달하세요. `/ws-stomp`에는 WebSocket 업그레이드가 필요합니다.

외부 요청을 받는 리버스 프록시는 연결 상대의 IP로 `X-Forwarded-For`를 설정합니다. 백엔드의 `KKAGONG_NETWORK_TRUSTED_PROXIES`에는 배포에서 사용하는 신뢰 프록시 주소를 등록하세요. API 계약은 [백엔드 연동 가이드](../be/docs/frontend-api-integration.md)를 참조하세요.

| 기존 화면 | 연결된 기능 |
| --- | --- |
| 입장·내 정보 | 게스트 가입, 구글·카카오 가입과 로그인, 기존 게스트의 소셜 계정 연동, 공개 ID, 닉네임·캐릭터·지원 음료, 방문 시각과 일별 집중 기록 |
| 타이머·오디오 | 타이머 조회와 시작·일시정지·재개·정지, STOMP 상태 동기화, 서버가 지원하는 시간 설정, 종료음·환경음·카페 음악 설정 |
| 공동 카페 | 방 배정, 좌석 확인과 이동, 개인 모드 전환, 손님 공책과 공개 할 일 조회, 신고 접수 |
| 할 일 | 계획일별 조회, 추가·수정·이동·삭제, 현재 슬롯, 완료·취소, 서울 날짜 기준 완료 달력과 공개 설정 |
| 공지·문의·알림 | 공지 목록과 상세, 좋아요, 기존 문의 양식의 접수, 알림함과 읽음 처리 |
| 운영 콘솔 | 운영자 세션과 CSRF, 실시간·기간 통계, 게스트 상세·조치, 문의 배정·답변·첨부, 신고 검토·결과, 제재와 IP 차단 이력 |

### 소셜 로그인과 계정 연동

정적 호스트에서 `/auth/social/google`과 `/auth/social/kakao` 요청을 각각 같은 경로 아래의 `index.html`로 연결하고 쿼리를 보존하세요. 백엔드의 구글·카카오 `LOGINRESULTURI`는 아래 프런트 URL을 사용합니다.

| 제공자 | `LOGINRESULTURI` 및 연동용 `REDIRECTURI` | 로그인용 `LOGINREDIRECTURI` |
| --- | --- | --- |
| Google | `https://kkagong.kro.kr/auth/social/google` | `https://api.kkagong.kro.kr/api/v1/guests/oauth/google/login/callback` |
| Kakao | `https://kkagong.kro.kr/auth/social/kakao` | `https://api.kkagong.kro.kr/api/v1/guests/oauth/kakao/login/callback` |

`KKAGONG_OAUTH_GOOGLE_REDIRECTURI`와 `KKAGONG_OAUTH_KAKAO_REDIRECTURI`를 표의 연동용 주소로 설정하고, 각 제공자에 연동 콜백과 로그인 콜백을 등록하세요. 로그인은 API에서 콜백을 처리한 뒤 `LOGINRESULTURI`로 이동합니다. 연동은 프런트에서 게스트 세션으로 연동 콜백 API를 호출하고, 성공하면 카페 `/`로 이동합니다.

로컬에서 `http://localhost:4173/`으로 프런트를 열었다면 구글 연동용 `KKAGONG_OAUTH_GOOGLE_REDIRECTURI`를 `http://localhost:4173/auth/social/google`로 설정하고 Google Cloud의 승인된 리디렉션 URI에 같은 주소를 등록하세요. 기존 로그인 콜백과 결과 페이지도 로컬에서 사용한다면 `KKAGONG_OAUTH_GOOGLE_LOGINREDIRECTURI`는 `http://localhost:8080/api/v1/guests/oauth/google/login/callback`, `KKAGONG_OAUTH_GOOGLE_LOGINRESULTURI`는 `http://localhost:4173/auth/social/google`로 설정합니다. `127.0.0.1`이나 다른 포트로 프런트를 열었다면 해당 프런트 주소에 맞춰 설정하세요.

`POST /api/v1/guests/me` 응답에 `linkedProviders` 배열이 있으면 그 값으로 **연동하기** 버튼을 표시합니다. 현재 응답에서는 이 필드를 제공하지 않아 프런트가 이 브라우저에서 성공을 확인한 계정을 기준으로 버튼을 숨깁니다.

### 기존 동작을 모두 서버에서 지원하는 데 필요한 변경

| 기존 동작 | 추가 또는 확장할 백엔드 계약 |
| --- | --- |
| 메뉴판의 전체 음료와 16자 닉네임 | `DrinkType`에 핫 음료·레모네이드·말차라떼·초코라떼를 추가하고 닉네임 최대 길이를 16자로 맞춥니다. 범위를 넘는 선택은 현재 브라우저에 저장됩니다. |
| 내 자리 선택 전 방 둘러보기, 실제 접속 인원, 음료 재주문과 잔량 | 좌석 점유 전 방 조회·예약, 참여자 접속 여부, 주문 시각과 잔량 동기화를 지원합니다. 현재 서버는 입장과 동시에 임시 좌석을 점유하고 화면은 선택 확인 후 내 캐릭터를 표시합니다. |
| 초 단위 설정, 독립적인 휴식 길이, 구간 직접 선택, 대기 상태로 건너뛰기, 탭을 닫은 동안의 타이머 진행 | 초 또는 밀리초 단위의 설정과 기존 입력 범위, 구간 선택·대기 전환 액션, 연결 종료 후 계속 진행할지 선택하는 설정을 지원합니다. 초 단위 설정과 직접 구간 전환은 브라우저에서 이어집니다. 서버 타이머는 마지막 연결이 끊기면 일시정지됩니다. |
| 일일 완료 횟수와 현재 뽀모도로 주기 복원 | 타이머나 집중 기록 응답에 서버 기준 자정 집계와 현재 주기의 완료 횟수를 포함합니다. 현재 횟수는 브라우저가 관측한 종료로 표시합니다. |
| 이전 날짜 할 일 생성·이동, 시작 시각 없이 종료 시각 설정, 완료한 할 일의 계획일 수정 | 하루 미완료 30개를 포함한 등록·수정 제약을 화면과 맞추고 계획일과 상세를 한 요청에서 변경할 수 있게 합니다. 현재 선택 항목과 완료 기록에 `plannedDate`를 반환하고 기존 브라우저 기록을 가져오려면 원래 `completedAt`을 받는 가져오기 API도 필요합니다. |
| 공지 작성자·조회수, 연결 상태와 별도의 서버 공지 | 공개 공지 응답의 작성자·조회수, 조회 기록 요청, 공지 이벤트를 지원합니다. 현재 조회수 자리는 `–`으로 표시됩니다. |
| 문의·신고 재시도 | 요청 키를 받고 동일한 요청의 접수 결과를 반환해 응답 유실 후 중복 접수를 방지합니다. |
| 운영 콘솔 이용자별 접속 상태, 전체 제재·IP 차단 필터, 무기한 IP 차단 | 목록에 접속 상태와 유효한 제재·차단 상태를 반환하고, 상세에 마스킹 IP에 대응하는 활성 차단 ID를 제공합니다. 기존 차단을 조회해 해제하려면 이 ID가 필요합니다. 새 IP 차단은 서버 기본값인 1시간으로 적용됩니다. |
| 운영 콘솔의 10분 이상 집중 사용자 동시 접속 피크와 요청 건수 | 기간 통계에 해당 사용자만의 동시 접속 피크를, 실시간 통계에 응답 시간의 집계 대상 요청 건수를 반환합니다. |
| 운영 콘솔 전체 조치 이력과 문의·신고 맥락 | 통합 조치 조회에 닉네임·권한·보관·삭제·IP 열람의 변경 전후와 연결된 케이스를 포함합니다. 문의에는 메모 이력을, 신고에는 신고자·첨부 자료·관리자 재배정 계약을 추가합니다. |

오늘의 메모, 화면 언어, 날씨·조명·카메라 설정, YouTube 재생 위치는 브라우저 설정입니다. 여러 기기에서 동기화하려면 해당 필드의 조회·저장 API가 필요합니다.

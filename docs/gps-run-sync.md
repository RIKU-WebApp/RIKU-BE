# GPS 러닝 개인 보관 API

휴대폰에서 측정을 마친 회원이 저장을 선택할 때만 호출한다. 측정 중 위치 전송이나 비회원 테스트 기록의 일괄 업로드는 지원하지 않는다. 이 API는 공식 출석, 거리 원장, 순위, 배지 또는 공개 프로필을 수정하지 않는다.

## 연동

기존 액세스 토큰을 Authorization 헤더에 넣는다. 서버가 인증한 회원 ID와 기기에서 만든 기록 ID를 함께 사용한다. 회원 ID는 요청에 넣지 않는다. 관리자도 타인의 GPS 기록을 열 수 없다.

| 요청 경로 | 성공 응답의 result |
| --- | --- |
| `PUT /user/gps-runs/{id}` | 저장한 RunSummary |
| `GET /user/gps-runs` | 시작 시각 내림차순의 RunSummary 배열. 기록이 없으면 빈 배열 |
| `GET /user/gps-runs/{id}` | SavedRun |
| `DELETE /user/gps-runs/{id}/route` | 좌표를 없앤 RunSummary |
| `DELETE /user/gps-runs/{id}` | `{"deleted":true}` |

성공 시 HTTP 200과 기존 응답의 `isSuccess=true`를 확인한다. PUT에는 `Content-Type: application/json`으로 SavedRun 전체를 보낸다.

- **RunSummary**에는 `id`, `startedAt`, `elapsedMs`, `distanceM`, `activeMs`, `finished`, `revision`, `pointCount`가 들어간다. ID는 부호 없는 32비트 정수 네 개를 하이픈으로 연결한 문자열이다.
- **SavedRun**은 요약에 `points` 배열을 추가한다. 각 점에는 `lat`, `lng`, `accuracy`, `t`, `segment`, 누적 `distanceM`과 `activeMs`가 필요하다. `speed`는 선택 사항이며 null도 허용한다. 거리와 정확도는 m, 속도는 m/s, 시각은 유닉스 기준 밀리초, 시간은 소수점이 가능한 밀리초다.
- **검증**은 완료 여부, 식별자 일치, 유한한 수, 좌표와 정확도 범위, 누적값의 순서와 요약 일치, 구간이 바뀌는 지점에서의 값 보존을 확인한다. 기기에서 경로를 삭제했다면 `pointCount=0`과 `points=[]`로 거리와 시간만 저장할 수 있다. 한 요청은 최대 4 MiB, 20,000점, 경과 시간 48시간, 거리 500 km로 제한한다.
- **재시도**는 같은 ID와 같은 본문으로 한다. 내용이 다르면 HTTP 409로 거절한다. 네트워크가 끊기면 성공 여부를 조회한 뒤 재시도한다. 잘못된 형식은 400, 미인증은 401, 타인 소유 또는 없는 기록은 404, 크기나 점 개수 초과는 413이다. 원본이나 응답의 좌표를 오류 로그에 기록하지 않는다.
- **삭제** 시 경로만 지우면 모든 위치 표본과 구간 페이스의 원자료가 사라진다. 전체 거리, 시작 시각과 시간은 유지하며 revision이 한 번 증가한다. 같은 삭제를 반복해도 revision은 다시 증가하지 않는다. 전체 삭제 시 보관 행이 사라진다. 삭제한 기록이 남아 있는 기기에서 다시 업로드하지 않도록 동기화 상태를 정리한다.

## 배포와 확인

운영 DB 프로필은 시작 시 `src/main/resources/db/gps-run.sql`을 실행한다. MySQL InnoDB의 `gps_run`을 추가하며 기존 테이블을 변경하지 않는다. 실제 회원 행 삭제 시 외래 키의 `ON DELETE CASCADE`가 개인 보관 기록을 지운다. 복구 가능한 일시 비활성화는 계정 삭제와 구분하며 로그인과 기록 접근을 차단한다. 서버에서 삭제해도 기기 브라우저의 사본은 별도로 남을 수 있다.

모바일 전용 출처 `capacitor://localhost`, `https://localhost`, `http://localhost`는 local, dev, test에서만 자동으로 허용한다. prod 또는 prodDB가 함께 활성화되면 기존 운영 설정을 유지한다. 운영 앱 공개 전에는 실제 앱 출처, 프록시 요청 한도, MySQL의 패킷 한도와 위치정보 보관 및 삭제 안내를 확인한다.

Java 17에서 `./gradlew test --tests "*GpsRunIntegrationTest"`로 H2 통합 검사를 실행한다. 운영 전에는 격리된 MySQL에서 DDL 재실행, 동일 ID 동시 저장, 경로 삭제 후 route가 NULL인지, 회원 삭제 후 해당 행이 남지 않는지도 확인한다.

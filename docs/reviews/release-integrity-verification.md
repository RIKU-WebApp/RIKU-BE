# 배포 전 검토 71건의 처리 기록

백엔드 main 55219f3, 프론트엔드 main b93d661 기준으로 발견한 71건을 원래 순서로 대조했다. P1 15건, P2 41건, P3 15건이다. 근거 열의 테스트 파일은 실행 사례를, 구현 파일은 수정 경로를 가리킨다. 한 테스트가 여러 행의 동작을 검증하는 경우도 있다.

| 번호 | 우선순위 | 최초 발견 사항 | 수정 또는 정책 결정 | 근거 |
|---:|:---:|---|---|---|
| 1 | P1 | 종료한 런을 취소하고 취소한 런을 다시 정산할 수 있다 | 마감 또는 취소된 글의 다음 전이를 거절하고 원장 상태를 보존한다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 2 | P1 | 출석 완료자도 취소해 출석 근거가 지워진다 | 출석 완료 참가자의 일반 신청 취소를 거절한다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 3 | P1 | 번개런 출석 정정 후 작성자 포인트가 본래 정산 규칙과 다르다 | 마감 시와 정정 시 모두 본인 이외 출석자가 있을 때 작성자에게 생성 포인트를 한 번 지급한다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 4 | P1 | 일일 출석을 동시에 적립할 수 있다 | 회원 쓰기 잠금과 한국 날짜 유일키로 한 날의 적립을 한 건으로 제한한다. | [AttendanceRaceAuditTest.java](../../src/test/java/RIKU/server/AttendanceRaceAuditTest.java) |
| 5 | P1 | 번개런 작성자가 참가를 취소하면 전체 출석 코드 발급이 막힌다 | 번개런 작성자가 자신의 참가 행을 삭제할 수 없도록 검사한다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 6 | P2 | 비활성 계정이 대기열에서 승급하고 자리를 차지한다 | 승급 후보를 읽을 때 활동 회원을 선별한다. 대기 페이지와 대기 인원 집계에도 반영했다. | [RunEnrollmentRepository.java](../../src/main/java/RIKU/server/domains/run/recruitment/RunEnrollmentRepository.java) |
| 7 | P2 | 대기 신청이 없는 일반 참여 API의 재전송은 작업을 되돌린다 | 새 클라이언트는 신청과 취소 의도를 전송한다. 서버는 같은 요청이 반복돼도 같은 상태를 반환한다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 8 | P2 | 훈련 페이서를 코드 발급 뒤에 배정하면 해당 코드로 출석할 수 없다 | 코드 발급 후 추가된 페이서도 참가 행과 유효한 코드로 출석할 수 있다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 9 | P2 | 가입자와 게시물의 참여 관계에 유일키가 없다 | 참가자와 페이서 양쪽에 글 및 회원 유일키를 둔다. 중복 자료가 있는 설치는 중단한다. | [BadgeMysqlIntegrationTest.java](../../src/test/java/RIKU/server/domains/community/BadgeMysqlIntegrationTest.java) |
| 10 | P2 | 훈련 페이서의 누락된 그룹을 저장한 뒤 상세 명단을 읽을 수 없다 | 훈련 계획과 페이서의 그룹을 검증하고 이전 자료의 누락 그룹도 상세에 표시한다. | [TrainingPostService.java](../../src/main/java/RIKU/server/domains/run/post/service/TrainingPostService.java) |
| 11 | P2 | 미래 런을 수동 출석 처리하고 포인트를 미리 정산할 수 있다 | 런 시작 전 수동 출석과 포인트 정산을 차단한다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 12 | P2 | 출석 코드의 만료와 입력 시도 예산이 없다 | 시작 시각으로부터 4시간 뒤 코드를 만료시키고 회원과 글별 10분간 오입력 5회를 제한한다. | [ParticipantService.java](../../src/main/java/RIKU/server/domains/run/participant/service/ParticipantService.java) |
| 13 | P2 | 비활성 페이서도 훈련 명단과 자동 출석 대상에 들어갈 수 있다 | 새 페이서 배정과 출석 코드 발급 시 활동 상태를 검사한다. | [TrainingPostService.java](../../src/main/java/RIKU/server/domains/run/post/service/TrainingPostService.java) |
| 14 | P1 | 프로필 수정과 권한 회수 또는 비밀번호 초기화가 서로의 변경을 덮어쓴다 | 프로필, 권한 일괄 변경과 암호 초기화가 같은 회원 쓰기 잠금을 획득한다. | [UserRepository.java](../../src/main/java/RIKU/server/domains/user/repository/UserRepository.java) |
| 15 | P1 | 입력 검증 오류가 비밀번호 원문을 응답에 포함한다 | 필드 검증 응답에서 제출값을 제외하고 필드명과 안내 메시지를 유지한다. | [FieldValidationControllerAdvice.java](../../src/main/java/RIKU/server/global/validation/FieldValidationControllerAdvice.java) |
| 16 | P1 | 삭제한 댓글의 원문과 작성자 정보가 응답에 남는다 | 삭제 댓글을 표시할 때 본문과 작성자 정보를 가린다. | [ReadCommentsResponse.java](../../src/main/java/RIKU/server/domains/run/comment/dto/response/ReadCommentsResponse.java) |
| 17 | P2 | 가입과 프로필 수정의 전화번호 유일성 규칙이 다르다 | 가입과 프로필에 같은 전화번호 비교 규칙을 적용하고 DB 유일키 충돌을 409로 처리한다. | [BadgeMysqlIntegrationTest.java](../../src/test/java/RIKU/server/domains/community/BadgeMysqlIntegrationTest.java) |
| 18 | P2 | 현재 비밀번호나 최근 재인증 없이 비밀번호를 변경한다 | 새 암호를 저장할 때 현재 암호를 대조한다. 프론트도 해당 입력을 받는다. | [UserService.java](../../src/main/java/RIKU/server/domains/user/service/UserService.java) |
| 19 | P2 | 관리자가 발급한 임시 비밀번호에 만료와 일회성 조건이 없다 | 임시 암호는 발급 후 한 시간 동안 유효하다. 새 암호로 교체해야 세션을 발급한다. | [AdminSecurityTest.java](../../src/test/java/RIKU/server/security/AdminSecurityTest.java) |
| 20 | P2 | 공개 계정 조회 및 복구 접수에 시도 횟수 제한이 없다 | 공개 경로에 IP별 예산을 두고 로그인, 계정 조회, 복구 접수에 학번별 예산을 추가했다. | [PublicAccountBudget.java](../../src/main/java/RIKU/server/domains/auth/service/PublicAccountBudget.java) |
| 21 | P2 | 완료한 복구 문의의 개인정보가 계속 보관된다 | 완료자와 완료 시각을 저장한다. 완료 문의의 개인정보를 응답에서 숨기고 30일 경과분을 정리한다. | [AdminSecurityTest.java](../../src/test/java/RIKU/server/security/AdminSecurityTest.java) |
| 22 | P2 | 리프레시 토큰을 발급하지만 갱신 경로가 없다 | 리프레시 토큰은 서버의 세션 하나와 연결한다. 갱신과 로그아웃 때 한 번만 소비한다. | [AdminSecurityTest.java](../../src/test/java/RIKU/server/security/AdminSecurityTest.java) |
| 23 | P2 | 회원 자격이 다시 활성화되면 예전 세션도 되살아날 수 있다 | 역할 또는 활동 상태 변경 때 세션 버전을 바꿔 변경 전 토큰을 무효화한다. | [JwtTokenProvider.java](../../src/main/java/RIKU/server/Security/JwtTokenProvider.java) |
| 24 | P2 | 마지막 활성 관리자를 잃을 수 있고 권한 변경 이력도 부족하다 | 활성 관리자 행을 순서대로 잠가 마지막 관리자 강등을 막고 민감한 변경의 대상과 커밋 결과를 기록한다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 25 | P2 | 공개 가입 직후 명단 접근 수준을 부원 승인 정책과 대조해야 한다 | 가입 즉시 NEW_MEMBER가 명단을 볼 수 있도록 기존 정책을 유지한다. 새 회원의 모집 명단 조회를 테스트한다. | [RecruitmentIntegrationTest.java](../../src/test/java/RIKU/server/domains/run/RecruitmentIntegrationTest.java) |
| 26 | P3 | 만료된 공통 인증 헤더가 공개 경로의 재로그인까지 막는다 | 공개 인증 요청은 오래된 인증 헤더가 있어도 로그인과 복구 요청을 처리한다. | [JwtAuthenticationFilter.java](../../src/main/java/RIKU/server/Security/JwtAuthenticationFilter.java) |
| 27 | P3 | 운영 CORS, 공개 API 문서와 프레임 정책의 허용 범위가 넓다 | 운영의 허용 출처를 설정값으로 제한한다. 운영 API 문서 공개를 끄고 프레임 삽입을 차단한다. | [SecurityConfig.java](../../src/main/java/RIKU/server/Config/SecurityConfig.java) |
| 28 | P3 | 학기 연장 오확정을 운영진 화면에서 정정할 수 없다 | 학기와 회원을 지정해 확정을 취소한다. 다른 학기의 확정과 독립적인 등급 변경을 보존하고 결과를 기록한다. | [SemesterRenewalService.java](../../src/main/java/RIKU/server/domains/admin/renewal/SemesterRenewalService.java) |
| 29 | P1 | 운영 JAR의 DB 초기화만으로 모집 스키마가 준비되지 않는다 | 모집 DDL을 운영 JAR에 포함하고 업그레이드 및 반복 적용을 MySQL에서 검증한다. | [BadgeMysqlIntegrationTest.java](../../src/test/java/RIKU/server/domains/community/BadgeMysqlIntegrationTest.java) |
| 30 | P1 | 대표 사진과 첨부 파일은 트랜잭션 실패 뒤 사라질 수 있다 | 이전 사진은 DB 커밋 뒤 삭제하고 새 사진은 롤백 시 정리한다. 삭제 대상은 소유 버킷과 경로로 제한한다. | [S3Uploader.java](../../src/main/java/RIKU/server/infra/storage/S3Uploader.java) |
| 31 | P1 | 실제 업로드 경로가 보안 공지의 영향을 받는 Tomcat 버전을 사용한다 | 웹 런타임과 내장 Tomcat을 갱신하고 새 실행 JAR를 빌드한다. | [build.gradle](../../build.gradle) |
| 32 | P1 | 프로필과 런 사진의 실제 형식과 S3 응답 형식을 검증하지 않는다 | 업로드 데이터를 디코딩해 화소와 형식을 확인한 뒤 검증한 포맷으로 다시 인코딩해 저장한다. | [ValidatedImage.java](../../src/main/java/RIKU/server/infra/storage/ValidatedImage.java) |
| 33 | P1 | DB 장애 중에도 이전 JAR의 복원을 정상으로 판정할 수 있다 | 새 버전 교체 전과 복구 후 DB를 포함한 readiness 확인을 요구한다. | [test_deploy.py](../../deploy/tests/test_deploy.py) |
| 34 | P2 | 그룹 이름 비교가 인원 표시 및 인증 거리에서 달라진다 | 그룹 점유 집계와 인증 거리 조인에서 그룹명을 대소문자와 후행 공백까지 일관되게 비교한다. | [verified-visits.sql](../../src/main/resources/badges/verified-visits.sql) |
| 35 | P2 | 게시글 중복 확인이 동시 생성에 취약하다 | 작성자 행을 잠근 뒤 중복 여부를 조회하고 생성해 동시에 들어온 요청을 직렬화한다. | [RecruitmentService.java](../../src/main/java/RIKU/server/domains/run/recruitment/RecruitmentService.java) |
| 36 | P2 | 수동 배지의 동시 중복 수여가 일반 오류로 끝난다 | 수여 대상 회원을 먼저 잠근 뒤 배지 중복을 확인해 기존 수여와 충돌하면 409를 반환한다. | [CommunityService.java](../../src/main/java/RIKU/server/domains/community/CommunityService.java) |
| 37 | P2 | 배지 정산 주기마다 전 회원의 전체 이력을 다시 계산한다 | 변경 회원을 커밋과 함께 큐에 기록한다. 5분 주기에는 최대 100명을 처리하고 매일 전체 이력을 보완한다. | [AutomaticBadges.java](../../src/main/java/RIKU/server/domains/community/AutomaticBadges.java) |
| 38 | P2 | 랭킹 캐시는 앱 인스턴스 또는 JVM 밖에서 바뀐 값을 무기한 유지할 수 있다 | 프로세스 내부 즉시 무효화와 5분 만료를 함께 사용한다. | [RankingCache.java](../../src/main/java/RIKU/server/domains/point/ranking/RankingCache.java) |
| 39 | P2 | 기록증 파일 검증과 회원별 저장 용량 제한이 부족하다 | 기록증은 실제 JPEG와 크기를 검증한다. 동시 업로드를 직렬화해 회원별 50 MiB 한도를 지킨다. | [RunCertificateController.java](../../src/main/java/RIKU/server/domains/community/RunCertificateController.java) |
| 40 | P2 | S3가 지원 종료 SDK와 고정 자격 증명에 묶여 있다 | AWS SDK v2와 기본 자격 증명 공급자를 사용하고 인스턴스 역할의 쓰기 범위를 업로드 경로로 제한한다. | [infrastructure.yml](../../deploy/infrastructure.yml) |
| 41 | P2 | 오래된 CI 실행이 최신 배포를 덮어쓸 수 있다 | CI 단계에서 브랜치의 최신 SHA를 확인하고 서버에서는 실행 및 재시도 번호의 역행을 막는다. | [test_deploy.py](../../deploy/tests/test_deploy.py) |
| 42 | P3 | 활동 이력, 기록증 목록과 명단은 크기 제한 없이 반환된다 | 활동 합계와 개인 기록 페이지를 분리한다. 기록증과 대기열에 페이지를 도입하고 신청 쓰기 응답을 축소한다. | [RecruitmentIntegrationTest.java](../../src/test/java/RIKU/server/domains/run/RecruitmentIntegrationTest.java) |
| 43 | P3 | 프로필, 관리자와 배지 집계에 필요한 실제 복합 인덱스는 배포 자료로 검증되지 않는다 | 회원과 종류별 일자 조회, 기간별 집계, 예정 글에 복합 인덱스를 추가한다. 합성 자료로 실행 계획을 확인한다. | [BadgeMysqlIntegrationTest.java](../../src/test/java/RIKU/server/domains/community/BadgeMysqlIntegrationTest.java) |
| 44 | P3 | 실패가 이어지면 배포 서버에 사용하지 않는 JAR가 쌓인다 | 실패한 교체 작업에서 현재 서비스가 참조하지 않는 임시 JAR와 디렉터리를 정리한다. | [test_deploy.py](../../deploy/tests/test_deploy.py) |
| 45 | P3 | Java 의존성 보안 갱신과 Gradle 배포본 검증이 자동화 대상에서 빠져 있다 | Gradle 의존성 자동 갱신 설정과 배포본 SHA-256 검증을 추가한다. | [gradle-wrapper.properties](../../gradle/wrapper/gradle-wrapper.properties) |
| 46 | P3 | 배지 획득일 스키마의 부분 적용을 시작 단계에서 놓친다 | 자동 수여를 켤 때 획득일과 변경 회원 큐를 포함한 필수 테이블과 열을 시작 시 검증한다. | [BadgeStorage.java](../../src/main/java/RIKU/server/domains/community/BadgeStorage.java) |
| 47 | P2 | 프로필과 관리자 집계가 실제 런 날짜 대신 신청 시점으로 출석 학기를 나눈다 | 프로필과 관리자 집계 모두 신청 시각 대신 런 날짜로 학기 출석을 계산한다. | [ParticipantRepository.java](../../src/main/java/RIKU/server/domains/run/participant/repository/ParticipantRepository.java) |
| 48 | P2 | 지연된 출석 정정이 다른 월이나 학기에 포인트를 적립한다 | 런 포인트의 활동 시각을 런 날짜로 지정하고 변경 시각은 별도로 기록한다. 기존 원장은 원시 시각을 보관하는 범위별 보정 SQL을 제공한다. | [repair-run-point-period.mysql.sql](../../deploy/sql/repair-run-point-period.mysql.sql) |
| 49 | P2 | 날짜 끝의 소수초가 제외된다 | 기간을 시작 이상, 다음 기간 시작 미만으로 조회해 말일의 소수초를 포함한다. | [UserPointRepository.java](../../src/main/java/RIKU/server/domains/point/repository/UserPointRepository.java) |
| 50 | P2 | 저장소 기본값으로 배포하면 학기 누적 범위가 3월부터 시작한다 | 저장소의 학기 시작 기본값을 2026년 8월 31일로 맞추고 환경 설정으로 교체할 수 있게 했다. | [application.yml](../../src/main/resources/application.yml) |
| 51 | P2 | 홈의 다음 런이 과거 미마감 게시물로 고정된다 | 홈에서 현재 시각 이후의 활동 중인 글을 조회해 미마감 과거 런을 건너뛴다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 52 | P2 | 게시글이 다른 댓글을 부모로 지정한 답글이 저장 후 사라진다 | 답글 생성 시 부모 댓글과 대상 게시글의 관계를 검증한다. | [CommentService.java](../../src/main/java/RIKU/server/domains/run/comment/service/CommentService.java) |
| 53 | P2 | 월초 한국 시간 출석이 잘못된 달에 표시된다 | 한국 날짜를 UTC 반개구간으로 조회한 뒤 각 적립 시각을 한국 날짜로 변환한다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 54 | P2 | 감사 시각과 출석 코드의 개방 시각이 JVM 기본 시간대에 따라 바뀐다 | 감사 필드와 출석 코드 개방 시각 계산에서 UTC를 명시한다. | [DateTimeUtils.java](../../src/main/java/RIKU/server/global/util/DateTimeUtils.java) |
| 55 | P2 | 번개런과 정규런 상세가 다른 유형의 게시물을 반환한다 | 번개런과 정규런 상세에서 요청한 유형과 실제 게시글 유형을 검사한다. | [RegularPostService.java](../../src/main/java/RIKU/server/domains/run/post/service/RegularPostService.java) |
| 56 | P2 | 그룹 구성 오류를 게시글 생성 실패로 바꾸고 이미지를 남긴다 | 그룹 설정 오류를 400 또는 409로 전달하고 실패한 생성의 업로드를 롤백 처리한다. | [GroupSettings.java](../../src/main/java/RIKU/server/domains/run/recruitment/GroupSettings.java) |
| 57 | P2 | 이벤트 랭킹이 역전 기간과 빈 원소를 허용한다 | 이벤트 랭킹에서 역전 기간과 빈 원소를 입력 단계에서 거절한다. | [ReadUserEventRankingRequest.java](../../src/main/java/RIKU/server/domains/point/dto/request/ReadUserEventRankingRequest.java) |
| 58 | P3 | 개인 기록 거리가 저장 응답과 재조회에서 달라질 수 있다 | 개인 거리 입력을 DB 소수 자릿수에 맞춰 검증한다. | [CommunityController.java](../../src/main/java/RIKU/server/domains/community/CommunityController.java) |
| 59 | P3 | 런 편집에서 필수 필드를 공백으로 바꿀 수 있다 | 편집 요청에 제목이나 장소를 보낸 경우 공백과 길이를 검사한다. | [UpdatePostRequest.java](../../src/main/java/RIKU/server/domains/run/post/dto/request/UpdatePostRequest.java) |
| 60 | P3 | 일괄 요청에 빈 원소가 있으면 입력 오류가 서버 오류가 된다 | 출석, 그룹, 권한 등 일괄 요청의 빈 원소를 검사해 입력 오류로 반환한다. | [ParticipantController.java](../../src/main/java/RIKU/server/domains/run/participant/controller/ParticipantController.java) |
| 61 | P3 | 업무 실패와 입력 오류에 부여하는 HTTP 상태가 일관되지 않다 | 인증, 접근 거부, 미발견, 충돌, 업로드 크기와 처리 실패를 구별해 HTTP 상태를 반환한다. | [GlobalRestControllerAdvice.java](../../src/main/java/RIKU/server/global/exception/GlobalRestControllerAdvice.java) |
| 62 | P1 | 출석 수정에 실패해도 마감하고 기존 상태로 포인트를 확정한다 | 네 종류의 런에서 편집한 출석과 마감을 한 서버 트랜잭션으로 처리하고 실패 시 정산을 롤백한다. | [ReleaseBusinessRulesTest.java](../../src/test/java/RIKU/server/ReleaseBusinessRulesTest.java) |
| 63 | P1 | 행사 마감이 다른 화면에서 저장한 출석을 되돌린다 | 변경한 회원과 변경 전 출석 상태만 보내고 서버가 잠금 안에서 이전 상태를 대조한다. 충돌 시 409로 마감을 중단한다. | [ManualAttendParticipantRequest.java](../../src/main/java/RIKU/server/domains/run/participant/dto/request/ManualAttendParticipantRequest.java) |
| 64 | P2 | 마지막 첨부 사진을 삭제해도 서버에 남는다 | 마지막 첨부 사진을 제거할 때 명시적인 전체 삭제 의도를 전송한다. | [PostService.java](../../src/main/java/RIKU/server/domains/run/post/service/PostService.java) |
| 65 | P2 | 훈련 참여 성공 응답을 상세 명단으로 해석한다 | 훈련 신청이 성공하면 상세 명단을 다시 읽는다. | [NewTrainingUser.tsx](https://github.com/RIKU-WebApp/RIKU-FE/pull/61/files) |
| 66 | P2 | 서버가 허용하는 일부 그룹명을 다르게 전송한다 | 그룹명을 URL 쿼리 파라미터로 인코딩해 공백과 예약 문자를 보존한다. | [NewTrainingUser.tsx](https://github.com/RIKU-WebApp/RIKU-FE/pull/61/files) |
| 67 | P3 | 피드백 링크에서 로그인하면 열려던 화면으로 돌아오지 않는다 | 피드백을 로그인 후 복귀할 수 있는 내부 경로로 인정한다. | [useLoginPage.ts](https://github.com/RIKU-WebApp/RIKU-FE/pull/61/files) |
| 68 | P2 | CI에서 검증한 배포 스크립트와 서버가 실행하는 버전의 일치를 확인하지 않는다 | CI에서 계산한 배포 스크립트 SHA-256을 SSM에 전달해 서버 실행 직전에 대조한다. | [run-command.py](../../deploy/run-command.py) |
| 69 | P2 | S3 지연이 같은 러닝의 신청과 출석을 함께 기다리게 한다 | DB 트랜잭션 밖에서 업로드를 마친 뒤 게시글 쓰기 잠금을 얻는다. 업로드 중 게시글이 바뀌면 409로 중단한다. | [PostService.java](../../src/main/java/RIKU/server/domains/run/post/service/PostService.java) |
| 70 | P3 | 프로필과 순위에서 숨길 회원이 DB 내부 일련번호로 고정돼 있다 | 고정 회원 ID 조건을 DB 정책 필드로 교체하고 기존 예외는 최초 마이그레이션에 한해 옮긴다. | [release-integrity.sql](../../src/main/resources/db/release-integrity.sql) |
| 71 | P3 | 여러 종류의 런에서 제목과 장소의 API 길이와 DB 길이가 다르다 | 런 종류별 생성과 편집에 제목 150자, 장소 200자 상한을 적용한다. | [UpdatePostRequest.java](../../src/main/java/RIKU/server/domains/run/post/dto/request/UpdatePostRequest.java) |

## 배포 결정에 필요한 조건

- 기존 회원과 글의 참가 또는 페이서 중복, 하이픈을 제외한 휴대전화 중복은 유일키를 만들기 전에 확인한다. 충돌 시 마이그레이션이 중단된다. [사전 점검 SQL](../../deploy/sql/release-integrity-preflight.mysql.sql)은 충돌 건수를 반환한다.
- 완료 시각이 없는 기존 완료 문의는 최초 이관 시각부터 30일의 보존 기간을 적용한다. 매일 한국 시간 03시 20분에 정리한다.
- 과거 포인트의 월별 보정은 자동 시작 SQL에 포함하지 않았다. 승인한 point_id 범위의 첫 값과 끝 값을 같은 MySQL 연결에서 @first_point_id, @last_point_id로 지정한 뒤 보정 SQL을 적용한다. 원래 시각을 별도 표에 남긴다. 동일한 보정 범위의 반복 실행도 검사했다. 이미 발급한 월간 훈장은 보존한다.
- 기존 운영 서버에서 readiness가 DB를 포함하는지, 인스턴스 역할이 해당 미디어 버킷에 접근 가능한지, 설치한 배포 스크립트와 SSM 문서가 같은 버전인지 확인한다. 백엔드를 먼저 적용하고 프론트를 교체한다.
- 공개 요청 예산은 앱 인스턴스별로 계산한다. 루프백 nginx 뒤의 서로 다른 클라이언트가 서로 다른 주소로 전달되는 것을 실제 Tomcat에서 검증했다. 운영의 프록시 전달 주소, 실제 인덱스 선택성, S3 지연과 실회원 트래픽은 배포 전 환경에서 확인할 항목이다.

## 검증 환경과 결과

- 백엔드는 Java 17, H2와 폐기 가능한 MySQL 8.0.36을 사용했다. Java 테스트 162건 가운데 기본 실행에서 MySQL 전용 1건을 제외한 161건이 통과했고, MySQL 전용 검사도 별도 실행에서 통과했다.
- 기존 인수 실패 6건은 마감 후 취소, 취소 후 정산, 출석 완료자 취소, 한국 날짜의 월 경계, 일일 동시 적립, 홈의 과거 미마감 런이다. 별도로 잘못된 편집을 포함한 마감의 전체 롤백과 오래된 명단의 409 충돌을 검사했다.
- 1,001명 대기열에서 기존 응답 136,435바이트, 첫 50명과 전체 집계 응답 7,091바이트였다. SQL은 각각 4회와 8회였다. 신청 쓰기 트랜잭션 안에서 전체 명단을 조회하는 경로는 새 클라이언트에서 제거했다.
- 실제 MySQL 실행 계획에서 회원, 적립 종류, 시각 조회는 ix_point_daily 인덱스를 사용했다. 기간 집계는 ix_point_period를 사용했다. MySQL 검사는 배지 증분 처리의 롤백과 재시도, 정책 필드 추가 도중 중단된 DDL 재개, 정책 수정 후 재실행, 중복 시 차단, 원장 보정 재실행까지 포함한다.
- 지연된 사진 업로드 대역이 응답을 기다리는 동안 다른 트랜잭션에서 같은 글의 마감을 완료했다. 늦게 도착한 사진 변경은 409로 거절하고 새 파일을 정리하는 것을 검사했다.
- 프론트는 Node 22에서 모듈 테스트 16건과 실제 앱의 로그인 화면 이동 1건을 실행했다. 배포 스크립트는 운영 접속 없이 Linux 모의 검사 13건을 실행했다.
- 실제 운영 반영 결과는 해당 병합 커밋의 GitHub Actions 배포 기록에서 확인한다.

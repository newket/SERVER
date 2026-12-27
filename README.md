# Newket Server

뉴켓은 콘서트, 페스티벌, 뮤지컬 등 원하는 아티스트의 공연 티켓팅 일정을 알려주는 서비스입니다. 관심 아티스트의 새 공연 소식을 알림으로 받을 수 있고, 티켓 오픈 하루 전과 한 시간 전 알림을 보냅니다.

서비스를 직접 기획하고 디자이너, 기획자와 3인 팀을 구성해 개발했습니다. 프론트엔드부터 백엔드, 배포까지 서비스 전체 개발 생애주기를 맡았습니다.

이 레포지토리는 뉴켓의 백엔드입니다. Kotlin과 Spring Boot로 작성된 멀티모듈 서버이며, 앱 API, 관리자 API, 공연 정보 수집, 푸시 알림을 담당합니다. 

## 앱 다운로드

- [Google Play](https://play.google.com/store/apps/details?id=com.newket.soyaa)
- [App Store](https://apps.apple.com/kr/app/%EB%89%B4%EC%BC%93-newket-%ED%8B%B0%EC%BC%93%ED%8C%85-%EC%95%8C%EB%A6%BC/id6738327768)

## 기술 스택

| 구분           | 사용 기술                                       |
|--------------|---------------------------------------------|
| Language     | Kotlin 1.9, Java 17                         |
| Framework    | Spring Boot 3.2, Spring Security, Spring Data JPA, Spring Data MongoDB |
| Build        | Gradle 8.8 (Kotlin DSL)                     |
| Database     | MySQL, MongoDB                              |
| Auth         | JWT (Access / Refresh), 카카오·애플·구글·네이버 소셜 로그인, 관리자 세션 |
| Notification | Firebase Cloud Messaging                    |
| Storage      | Amazon S3                                   |
| Crwaling     | Playwright, Jsoup                           |
| Open API     | Slack, Gemini |
| Monitoring   | Spring Boot Actuator, Prometheus, Grafana   |

## 멀티모듈 구조

실행 가능한 애플리케이션은 `newket-api` 하나이고, 나머지 모듈은 라이브러리 jar로 빌드됩니다. `NewketApplication`이 모든 모듈의 패키지를 컴포넌트 스캔합니다.


| 모듈 이름 | 계층 / 역할                                                                 | 주요 내용 및 특징                                                                                                  |
| :--- |:------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------|
| **`newket-api`** | **HTTP 진입점** <br>`Controller`, `Boot Application`                       | • `/api` 컨트롤러를 통해 앱 및 관리자 API의 진입점 제공<br>• 오직 이 모듈만 `BootJar`로 활성화                                          |
| **`newket-application`** | **유스케이스 계층** <br>`Service`                                              | • 인증, 티켓, 아티스트, 알림, 사용자, 어드민 등의 유스케이스 서비스 조합<br>                                                            |
| **`newket-domain`** | **도메인 모델 & 비즈니스 로직** <br>`Reader` / `Appender` / `Modifier` / `Remover` | • 티켓, 아티스트, 사용자, 알림 설정 등의 CRUD 책임 분리<br>• 조회(`Reader`), 생성(`Appender`), 수정(`Modifier`), 삭제(`Remover`) 책임 분리 |
| **`newket-infra`** | **영속성 계층** <br>`MySQL (JPA)`, `MongoDB`                                 | • MySQL 엔티티 및 JPA 리포지토리, MongoDB 도큐먼트 및 리포지토리 구현<br>• 도메인 모듈이 본 구현체를 직접 참조 및 사용                             |
| **`newket-client`** | **외부 시스템 연동** <br>`External Integration`                                | • FCM, 카카오·애플 OAuth, AWS S3, Slack, 웹 크롤링, Google Gemini API 호출 담당                                          |
| **`newket-scheduler`** | **배치 및 스케줄러** <br>`Cache Sync`, `Notification`                          | • MongoDB 버퍼를 캐시에 반영 및 정합성 관리 (필요 시 캐시 삭제)<br>• 신규 공연, 추가 예매, 라인업 추가, 티켓 오픈 알림 자동 발송                                   |
| **`newket-core`** | **공통 및 인프라 설정** <br>`Security`, `Common Config`                         | • JWT 발급 및 검증, Spring Security, CORS 설정, 공통 예외 처리 전담                                                        |





의존 방향은 아래와 같습니다. 상위 모듈이 하위 모듈을 참조합니다.

```mermaid
flowchart TD
    api[newket-api]
    application[newket-application]
    scheduler[newket-scheduler]
    client[newket-client]
    domain[newket-domain]
    infra[newket-infra]
    core[newket-core]

    api --> application
    api --> scheduler
    api --> client
    api --> domain
    api --> infra
    api --> core
    application --> domain
    application --> client
    application --> infra
    application --> core
    scheduler --> domain
    scheduler --> client
    scheduler --> infra
    scheduler --> core
    client --> domain
    client --> infra
    client --> core
    domain --> infra
    domain --> core
    infra --> core
```

## 데이터베이스

원본 데이터는 MySQL에 두고, MongoDB는 오픈 예정·예매 중인 티켓을 MySQL 내용과 동일하게 둔 캐시입니다. 

오픈예정·예매 중인 티켓 조회, 검색 등은 MongoDB에서 조회하고, 

예매 종료된 티켓, 티켓 상세페이지, 아티스트 정보, 사용자, 사용자의 알림 상태 등은 MySQL에서 조회합니다.

### MySQL

공연, 아티스트, 회원, 알림의 기준 데이터입니다.

| 영역 | 주요 엔티티 |
| --- | --- |
| 공연 | `Ticket`, `Place`, `TicketEventSchedule`, `TicketSaleUrl`, `TicketSaleSchedule`, `TicketPrice` |
| 아티스트 | `Artist`, `GroupMember`, `TicketArtist`, `TicketLineup`, `MusicalArtist` |
| 사용자 | `User`, `UserDevice`, `RefreshToken` |
| 알림 | `ArtistNotification`, `TicketNotification`, `Notification` |
| 관리자 | `AdminUser` |

공연 장르는 `CONCERT`, `FESTIVAL`, `MUSICAL`입니다. 티켓 판매처는 `nol 티켓`, `Yes24`, `멜론티켓`, `티켓링크` 등 입니다.

### MongoDB

MySQL에 나뉜 공연, 일정, 판매 일정, 아티스트를 하나의 문서로 합쳐 읽기 비용을 줄입니다.

| 컬렉션 | 역할 |
| --- | --- |
| `ticket_buffer` | 관리자가 등록한 공연의 대기 문서. 앱에는 아직 노출하지 않습니다. |
| `ticket_cache` | 앱이 조회하는 캐시. 판매 전·판매 중 목록, 검색, 아티스트별 공연에 사용합니다. |
| `ticket_sale_buffer` | 발송을 기다리는 추가 예매 알림. |
| `ticket_artist_buffer` | 발송을 기다리는 라인업 추가 알림. |

등록 흐름은 MySQL에 원본을 저장한 뒤 `ticket_buffer`에 같은 내용을 문서화하고, 스케줄러가 매일 2시에 `ticket_buffer`를 `ticket_cache`로 옮긴 다음 관심 아티스트 알림을 보내는 순서입니다. 매일 자정에 판매가 끝난 캐시는 삭제됩니다.

이미 앱에 공개된 공연을 수정하면 MySQL과 `ticket_cache`에 바로 반영됩니다. 이때 관리자가 알림 발송을 선택하면 새로 추가된 예매 일정은 `ticket_sale_buffer`에, 새로 추가된 아티스트는 `ticket_artist_buffer`에 저장하고, 스케줄러가 정해진 시간에 발송 이력을 저장하고 버퍼를 비운 다음 푸시를 발송합니다.

## 주요 기능

### 앱 API

- 소셜 로그인과 회원가입, Access Token·Refresh Token 재발급, 탈퇴
- 장르별 오픈 예정·예매 중인 티켓 목록, 검색, 자동완성, 티켓 상세 조회, 아티스트의 그룹·그룹의 멤버 조회
- 관심 아티스트 등록과 아티스트별 공연 조회
- 티켓 오픈 알림 신청, 알림 목록 조회
- 기기 토큰 등록과 알림 수신 설정
- 등록되지 않은 아티스트, 앱 문의 요청 slack으로 전송

### 관리자 API

- 관리자 로그인, 30일 로그인 유지
- 공연·뮤지컬 조회,등록,수정,삭제
- 공연 수정 시 추가 예매·라인업 추가 알림 예약, 예약된 알림 조회·취소
- 아티스트·그룹·공연장 관리
- 티켓 공지 크롤링과 AI를 이용한 공연 정보 자동화 추출
- 아티스트·공연장 추천과 바로 등록, 그룹과 멤버 한 번에 등록
- 포스터 이미지 S3 업로드

#### 관리자 공연 등록: 공연 정보 자동 추출

관리자가 공연을 등록할 때 직접 입력하는 내용을 줄여주는 기능입니다. 관리자는 자동으로 채워진 값을 확인하고 필요한 부분만 고쳐 등록합니다.

1. **링크 입력**: 관리자가 `nol 티켓`, `Yes24`, `멜론티켓`, `티켓링크`의 공연 링크를 입력합니다. 공지에 없는 출연진, 공연 일시, 예매 일정, 가격, 장소는 추가 정보로 함께 적을 수 있고, 공지와 내용이 다르면 추가 정보를 우선합니다.
2. **자동 추출**: 서버가 공지를 크롤링하고, Gemini가 출연진, 장소, 공연 일시, 가격을 추출해 관리자 등록 화면에 채울 값을 만듭니다. Gemini 요청 제한, 일일 사용량 초과, 서버 과부하로 실패하면 언제 다시 시도하면 되는지 관리자에게 알려줍니다.
3. **확인할 정보 안내**: DB에 없거나 동명이인이 있어 확인이 필요한 출연자, 공지에 적힌 장소 이름, 시간이 적혀 있지 않은 공연 날짜를 관리자에게 따로 알려줍니다.
4. **아티스트·공연장 보완**: DB에 등록된 비슷한 후보와 네이버 검색 결과를 추천하고, 없으면 관리자가 바로 등록할 수 있습니다. 그룹은 멤버까지 크롤링해 DB의 아티스트와 연결하고, 같은 사람인지 확실하지 않으면 후보로 보여줍니다.

### 알림

FCM으로 네 종류의 푸시를 보냅니다. 발송 이력은 MySQL `Notification`에 남기고, 이력 저장 트랜잭션이 커밋된 뒤에 푸시를 발송합니다.

- **새 공연**: 매일 오후 2시에 `ticket_buffer`가 `ticket_cache`로 반영될 때, 해당 아티스트를 관심 등록하고 아티스트 알림을 켠 사용자에게 발송합니다.
- **추가 예매**: 관리자가 예약한 알림을 매일 오전 10시에, 출연 아티스트를 관심 등록하고 아티스트 알림을 켠 사용자에게 발송합니다. 추가된 일정이 여러 개면 가장 빠른 일정으로, 관심 아티스트가 여러 명 출연해도 공연마다 한 번만 보냅니다.
- **라인업 추가**: 관리자가 예약한 알림을 매일 오후 2시에, 새로 추가된 아티스트를 관심 등록하고 아티스트 알림을 켠 사용자에게 발송합니다.
- **티켓 오픈**: 판매 일정 기준 하루 전과 한 시간 전에, 해당 티켓 알림을 신청하고 티켓 알림을 켠 사용자에게 발송합니다.

### 모니터링

운영 환경에서 `/actuator/prometheus`로 지표를 노출하고, Prometheus가 5초마다 수집해 Grafana에서 확인합니다. API 응답 시간은 p50·p95·p99로 기록합니다.
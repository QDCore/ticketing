# Ticketing

공연 예매 백엔드 서비스. **한정된 좌석에 요청이 몰릴 때 어떻게 정합성을 지킬 것인가**를 주제로 만들었습니다.

동시성 제어 방식 세 가지를 직접 구현하고 같은 조건에서 측정해 비교했습니다. 각 단계는 커밋으로 남아 있어, 문제를 발견하고 원인을 분석해 해결한 과정을 히스토리로 따라갈 수 있습니다.

---

## 기술 스택

| 분류 | 사용 기술 |
|---|---|
| 언어 / 런타임 | Java 21 |
| 프레임워크 | Spring Boot 3.5.16, Spring Data JPA, Spring Security |
| 데이터베이스 | MySQL 8.0 (InnoDB) |
| 캐시 / 분산 락 | Redis 7 |
| 인증 | JWT (jjwt 0.12.6) |
| 빌드 / 인프라 | Gradle, Docker Compose |
| 테스트 | JUnit 5, AssertJ |

---

## 이 프로젝트의 핵심

### 1. 문제: 락 없는 예매 코드는 어떻게 무너지는가

좌석을 차감하는 코드는 겉보기에 문제가 없었습니다.

```java
ConcertSchedule schedule = concertService.getScheduleEntity(scheduleId);
schedule.decreaseSeats(count);   // 내부에서 잔여석을 검사하고 차감
```

요청이 하나씩 들어오면 정상 동작합니다. 실제로 단건 시나리오 테스트 14개가 모두 통과했습니다.

**좌석 10석에 100명을 동시에 붙이자 결과가 달라졌습니다.**

```
예매 성공       : 8
예매 실패       : 92
DB 잔여 좌석    : 3
실제 발행 티켓  : 8

8 + 3 = 11 ≠ 10          ← 차감 1건이 사라짐 (Lost Update)
실패 92건 전부 MySQL Deadlock
```

예상은 "재고가 음수가 된다"였지만, 실제로는 **초과 예매 이전에 서비스가 먼저 마비**됐습니다. 100명 중 92명이 데드락 에러를 받았습니다.

### 2. 원인: InnoDB가 알려준 것

추측 대신 MySQL에 직접 물었습니다.

```sql
SHOW ENGINE INNODB STATUS;
```

```
*** (1) HOLDS THE LOCK(S):   lock mode S           ← 공유 락을 쥐고
*** (1) WAITING FOR:         lock_mode X waiting   ← 배타 락을 기다림
*** (2) 트랜잭션도 동일       →  순환 대기 = 데드락

update concert_schedule set ... remaining_seats=3 ... where id=1   ← 트랜잭션 (1)
update concert_schedule set ... remaining_seats=3 ... where id=1   ← 트랜잭션 (2)
```

두 가지가 동시에 드러났습니다.

**데드락의 원인은 락 획득 순서**였습니다. JPA는 커밋 시점에 INSERT를 UPDATE보다 먼저 내보냅니다. 그래서 `reservation` INSERT가 외래키 확인을 위해 부모 행(`concert_schedule`)에 **S락**을 먼저 잡고, 뒤이은 좌석 UPDATE가 같은 행의 **X락**을 요구합니다. 모든 트랜잭션이 S를 쥔 채 X를 기다리니 아무도 진행하지 못합니다.

**Lost Update의 증거**는 리포트 안에 그대로 있었습니다. 서로 다른 두 트랜잭션이 똑같이 `remaining_seats=3`을 쓰려 하고 있습니다. 둘 다 차감 전 값을 읽고 각자 계산한 결과입니다.

### 3. 해결: 세 가지 방식

| 방식 | 구현 | 핵심 |
|---|---|---|
| **비관적 락** | `@Lock(PESSIMISTIC_WRITE)` → `SELECT ... FOR UPDATE` | 조회 시점부터 X락을 잡아 락 획득 순서를 통일 |
| **낙관적 락** | `@Version` + 트랜잭션 밖 재시도 | 커밋 시점에 버전을 검사하고 충돌하면 재시도 |
| **분산 락** | Redis `SET NX PX` + Lua 해제 | 조율을 DB 바깥으로 분리 |

세 방식 모두 정합성을 완전히 보장합니다. 실패의 **성격**이 바뀐 것이 핵심입니다.

```
적용 전 : Deadlock 92건        ← 시스템 결함
적용 후 : NotEnoughSeats 90건  ← 정상적인 비즈니스 실패 (정말 자리가 없음)
```

---

## 측정 결과

### 서비스 계층 측정 (좌석 10석 / 동시 요청 100건, 3회 반복)

| | 락 없음 | 비관적 락 | 낙관적 락 | Redis 분산 락 |
|---|---|---|---|---|
| 예매 성공 | 8 | 10 | 10 | 10 |
| DB 잔여 좌석 | 3 | 0 | 0 | 0 |
| 정합성 | **8+3=11 ✗** | 10+0=10 ✓ | 10+0=10 ✓ | 10+0=10 ✓ |
| 재시도 | – | 0 | 490회 | – |
| 소요 시간 | – | **556~621ms** | 935~1053ms | 1031~1050ms |
| 실패 사유 | Deadlock 92 | NotEnoughSeats 90 | NotEnoughSeats 90 | NotEnoughSeats 90 |

### HTTP 부하 측정 (좌석 100석 / 동시 사용자 300명, 3회 반복)

톰캣·인증 필터·JSON 직렬화까지 포함한, 사용자가 체감하는 값에 가까운 측정입니다.

| 방식 | 성공 | 실패 | TPS | p50 | p95 | p99 |
|---|---|---|---|---|---|---|
| **비관적 락** | 100 | 200 | **278~313** | 812~923ms | 934~1047ms | 943~1058ms |
| 낙관적 락 | 100 | 200 | 52~57 | 5142~5575ms | 5275~5719ms | 5296~5742ms |
| Redis 분산 락 | 100 | 200 | 109~117 | 1954~2082ms | 2487~2687ms | 2549~2732ms |

세 방식 모두 300건 전부 정상 응답(`201` 100건 + `409` 200건)을 받았고, 초과 예매는 한 건도 없었습니다.

### 결과 해석

**이 조건에서는 비관적 락이 가장 빠릅니다.** 낙관적 락 대비 약 5.5배, 분산 락 대비 약 2.6배의 처리량입니다.

교과서에는 흔히 "낙관적 락이 더 빠르다"고 쓰여 있지만, 그것은 **충돌이 드물 때**의 이야기입니다. 티켓 예매는 100명이 같은 행 하나를 두고 다투는 구조라 충돌이 기본값이고, 재시도가 490회까지 치솟으면서 그 대기 시간이 그대로 응답 시간에 얹힙니다.

분산 락이 가장 빠르지 않은 것도 자연스러운 결과입니다. 매 요청마다 Redis 왕복이 더해지는데, DB가 한 대인 지금 조건에서는 그 비용으로 얻는 것이 없습니다. 분산 락의 값어치는 **DB 커넥션을 점유하지 않는다**는 점과 **여러 서비스가 같은 자원을 두고 경합할 때** 드러납니다.

> 결론: 정답은 조건에 따라 다르며, 그 판단은 측정으로 해야 합니다.

---

## 구현에서 주의한 것들

### 낙관적 락: `@Version`만으로는 데드락이 사라지지 않았다

`@Version`을 붙였는데도 첫 측정에서 **성공 8 / 데드락 92**로 락 없을 때와 동일한 결과가 나왔습니다.

`@Version`은 Lost Update를 막는 장치일 뿐 **락 획득 순서를 바꾸지 않습니다.** INSERT가 UPDATE보다 먼저 나가는 구조는 그대로였습니다. 좌석 차감 직후 `flush()`로 UPDATE를 먼저 내보내 X락을 선점하게 하자 데드락이 사라졌습니다.

```java
schedule.decreaseSeats(request.count());
entityManager.flush();   // UPDATE를 INSERT보다 먼저 보내 락 순서를 통일
```

### 낙관적 락: 재시도는 트랜잭션 바깥에 있어야 한다

충돌은 커밋 시점에 발생하고, 그때 트랜잭션은 이미 롤백이 확정된 상태입니다. 같은 트랜잭션 안에서 재시도해도 소용이 없습니다. 또한 같은 클래스 안에서 자기 메서드를 호출하면 스프링 프록시를 거치지 않아 `@Transactional`이 아예 동작하지 않습니다.

그래서 재시도는 `OptimisticReservationExecutor`라는 **별도 빈**이 담당하며, 이 클래스에는 `@Transactional`을 붙이지 않습니다.

### 분산 락: TTL, 소유자 확인, 락 범위

Redisson 같은 라이브러리 대신 직접 구현했습니다. 다음 세 가지를 이해하는 것이 목적이었습니다.

**TTL은 필수입니다.** 락을 잡은 서버가 죽으면 키를 지워 줄 주체가 없습니다. TTL이 없으면 해당 회차는 영구히 예매 불가가 됩니다.

**해제할 때 소유자를 확인해야 합니다.** A의 처리가 길어져 TTL이 먼저 만료되고 그 틈에 B가 락을 잡았는데 A가 뒤늦게 `DEL`을 호출하면 B의 락을 지워 버립니다. 값에 UUID 토큰을 넣고, 확인과 삭제를 Lua 스크립트로 원자 실행합니다.

```lua
if redis.call('get', KEYS[1]) == ARGV[1] then
    return redis.call('del', KEYS[1])
else
    return 0
end
```

**락의 범위가 트랜잭션보다 넓어야 합니다.**

```
[올바름]  락 획득 → 트랜잭션 시작 → 좌석 차감 → 커밋 → 락 해제
[틀림]    트랜잭션 시작 → 락 획득 → 좌석 차감 → 락 해제 → 커밋
                                                    ↑ 이 틈에 다음 요청이
                                                      커밋 전 좌석 수를 읽음
```

틀린 쪽은 락을 걸었는데도 초과 예매가 발생합니다.

### 부하 테스트: 서버 수용량이 병목이 되지 않도록

첫 측정에서 일부 요청이 `ConnectException`으로 실패했습니다. 톰캣 기본값(`threads.max=200` + `accept-count=100`)이 동시 300 요청의 경계에 걸린 것이었습니다. 측정 대상이 아닌 요소가 병목이 되면 비교가 오염되므로 수용량을 늘린 뒤 다시 측정했습니다.

---

## 도메인 설계

```
Member                          Concert
  │ 1                             │ 1
  │                               │
  │ N                             │ N
Reservation ──── N : 1 ──── ConcertSchedule
```

| 엔티티 | 역할 | 주요 필드 |
|---|---|---|
| `Member` | 회원 | email(unique), password(BCrypt), nickname |
| `Concert` | 공연 | title, artist, venue, description |
| `ConcertSchedule` | 회차 | startAt, totalSeats, **remainingSeats**, price, version |
| `Reservation` | 예매 | count, totalPrice, status(RESERVED/CANCELED) |

**좌석을 지정석이 아니라 잔여 수량으로 설계**했습니다. 지정석은 `UNIQUE` 제약만으로 중복이 막혀 동시성 문제가 드러나지 않습니다. 잔여 수량 차감은 전형적인 Read-Modify-Write 구조라 이 프로젝트의 주제를 다루기에 적합합니다.

`totalPrice`는 예매 시점의 가격으로 계산해 저장합니다. 이후 공연 가격이 바뀌어도 이미 발생한 결제 금액은 변하지 않아야 하기 때문입니다.

---

## API

인증이 필요한 요청은 `Authorization: Bearer {token}` 헤더가 필요합니다.

### 회원

| 메서드 | 경로 | 설명 | 인증 | 응답 |
|---|---|---|---|---|
| POST | `/api/members/signup` | 회원가입 | – | 201 / 400 / 409 |
| POST | `/api/members/login` | 로그인, JWT 발급 | – | 200 / 401 |
| GET | `/api/members/me` | 내 정보 | 필요 | 200 / 401 |

### 공연

| 메서드 | 경로 | 설명 | 인증 | 응답 |
|---|---|---|---|---|
| POST | `/api/concerts` | 공연 등록 | 필요 | 201 / 400 / 401 |
| GET | `/api/concerts` | 공연 목록 | – | 200 |
| GET | `/api/concerts/{id}` | 공연 상세 | – | 200 / 404 |
| POST | `/api/concerts/{id}/schedules` | 회차 등록 | 필요 | 201 / 400 / 404 |
| GET | `/api/concerts/{id}/schedules` | 회차 목록 | – | 200 / 404 |

### 예매

| 메서드 | 경로 | 설명 | 인증 | 응답 |
|---|---|---|---|---|
| POST | `/api/reservations` | 예매 | 필요 | 201 / 400 / 404 / 409 |
| GET | `/api/reservations/me` | 내 예매 목록 | 필요 | 200 |
| GET | `/api/reservations/{id}` | 예매 상세 | 필요 | 200 / 403 / 404 |
| DELETE | `/api/reservations/{id}` | 예매 취소 | 필요 | 200 / 403 / 409 |

예매 요청은 `?lockStrategy=PESSIMISTIC|OPTIMISTIC|REDIS`로 동시성 제어 방식을 고를 수 있습니다. 세 방식을 같은 조건에서 비교하기 위해 열어 둔 파라미터이며, 생략하면 `PESSIMISTIC`이 사용됩니다. 어느 값을 주든 정합성은 동일하게 보장됩니다.

### 오류 응답

```json
{ "status": 409, "message": "잔여 좌석이 부족합니다. 남은 좌석=0, 요청 매수=1" }
```

| 코드 | 사용 상황 |
|---|---|
| 400 | 입력값 검증 실패 |
| 401 | 인증 실패 (로그인 실패 시 이메일/비밀번호를 구분하지 않음) |
| 403 | 타인의 예매에 접근 |
| 404 | 대상 없음 |
| 409 | 좌석 부족, 중복 취소, 락 획득 실패 |

로그인 실패 시 "없는 이메일"과 "틀린 비밀번호"에 동일한 메시지를 반환합니다. 구분해서 알려주면 특정 이메일의 가입 여부가 노출되기 때문입니다.

---

## 실행 방법

### 사전 요구사항

- JDK 21
- Docker Desktop

### 1. 인프라 기동

```bash
docker compose up -d
```

MySQL 8.0(3306)과 Redis 7(6379)이 실행됩니다.

### 2. 애플리케이션 실행

```bash
./gradlew bootRun
```

서버는 `http://localhost:8080`에서 실행됩니다.

### 3. 동작 확인

```bash
curl -X POST http://localhost:8080/api/members/signup \
  -H "Content-Type: application/json" \
  -d '{"email":"test@test.com","password":"password123","nickname":"테스터"}'
```

---

## 테스트

```bash
./gradlew test        # 단위 · 통합 테스트 (동시성 테스트 3종 포함)
./gradlew loadTest    # HTTP 부하 테스트
```

부하 테스트는 수십 초가 걸려 일반 테스트 실행에서 `@Tag("load")`로 분리했습니다. 두 명령 모두 MySQL과 Redis가 떠 있어야 합니다.

| 테스트 | 내용 |
|---|---|
| `ReservationConcurrencyTest` | 비관적 락 — 10석에 100명 동시 요청 |
| `ReservationOptimisticLockTest` | 낙관적 락 — 동일 조건 + 재시도 횟수 측정 |
| `ReservationRedisLockTest` | 분산 락 — 동일 조건 + 락 키 잔존 검증 |
| `ReservationLoadTest` | HTTP 부하 — TPS 및 응답 시간 분포 측정 |

동시성 테스트는 `CountDownLatch` 세 개(`ready` / `start` / `done`)로 모든 스레드를 출발선에 세운 뒤 동시에 출발시킵니다. 반복문으로 스레드를 만들기만 하면 먼저 만들어진 스레드가 이미 작업을 끝내 버려 동시성 문제가 드러나지 않습니다.

---

## 프로젝트 구조

도메인별로 나눈 패키지 구조입니다. 관련된 코드가 한곳에 모여 있어 기능 단위로 찾고 수정하기 좋습니다.

```
com.ticketing
├── concert
│   ├── entity        Concert, ConcertSchedule
│   ├── repository    ConcertRepository, ConcertScheduleRepository
│   ├── service       ConcertService
│   ├── controller    ConcertController
│   ├── dto
│   └── exception
├── member            회원 · 인증
├── reservation
│   ├── service       ReservationService
│   │                 ReservationFacade              전략 분기
│   │                 OptimisticReservationExecutor  낙관적 락 재시도
│   │                 RedisLockReservationExecutor   분산 락
│   └── ...
└── global
    ├── jwt           JwtProvider, JwtAuthenticationFilter, EntryPoint
    ├── lock          RedisLockManager
    ├── config        SecurityConfig
    └── exception     GlobalExceptionHandler
```

---

## 진행 기록

각 단계가 커밋으로 남아 있습니다.

| 커밋 | 내용 |
|---|---|
| `5917e28` | 예매 API 구현 — 동시성 제어 없는 초기 버전 |
| `06678e1` | 동시성 문제를 재현하는 테스트 추가 (**실패 상태로 커밋**) |
| `5c1bb6b` | 비관적 락으로 초과 예매와 데드락 해결 |
| `ec67680` | 낙관적 락 추가 및 비교 측정 |
| `f54c1aa` | Redis 분산 락 추가 및 세 방식 비교 |

문제를 재현한 테스트를 **실패하는 상태 그대로** 커밋했습니다. 해결된 결과만 남기면 무엇을 해결했는지 알 수 없기 때문입니다.

---

## 앞으로 할 것

- GitHub Actions CI 구성
- 좌석 지정 예매로 확장 (현재는 잔여 수량 차감 방식)
- 대기열 도입 — 지금은 락을 얻지 못하면 실패하지만, 순번을 부여해 공정성을 보장하는 방식 검토
- 운영 환경 설정 분리 (JWT 시크릿 등 민감 정보의 환경변수 주입)

# Ticketing

[![CI](https://github.com/QDCore/ticketing/actions/workflows/ci.yml/badge.svg)](https://github.com/QDCore/ticketing/actions/workflows/ci.yml)

공연 예매 백엔드 서비스. **한정된 좌석에 요청이 몰릴 때 어떻게 정합성을 지킬 것인가**를 주제로 만들었습니다.

동시성 제어 방식 세 가지를 직접 구현하고 같은 조건에서 측정해 비교했습니다. 각 단계가 커밋으로 남아 있어, 문제를 발견하고 원인을 분석해 해결한 과정을 히스토리로 따라갈 수 있습니다.

> 이 README는 **나중에 다시 보며 공부할 수 있도록** 쓰여 있습니다. 결과뿐 아니라 왜 그렇게 했는지, 무엇을 틀렸고 어떻게 고쳤는지까지 담았습니다.

---

## 목차

1. [빠른 시작](#빠른-시작)
2. [이 프로젝트로 공부하는 법](#이-프로젝트로-공부하는-법)
3. [핵심: 동시성 문제와 해결 과정](#핵심-동시성-문제와-해결-과정)
4. [측정 결과](#측정-결과)
5. [개념 노트](#개념-노트)
6. [구현에서 주의한 것들](#구현에서-주의한-것들)
7. [도메인 설계](#도메인-설계)
8. [API](#api)
9. [테스트](#테스트)
10. [프로젝트 구조](#프로젝트-구조)
11. [트러블슈팅 기록](#트러블슈팅-기록)
12. [용어 사전](#용어-사전)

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
| CI | GitHub Actions |

---

## 빠른 시작

### 필요한 것

- JDK 21
- Docker Desktop

### 방법 1. 전부 컨테이너로 (가장 간단)

```bash
docker compose up -d --build
```

앱(8080), MySQL(3306), Redis(6379)가 함께 뜹니다. MySQL과 Redis의 헬스체크가 통과한 뒤에 앱이 시작되므로 접속 실패로 죽는 일이 없습니다.

```bash
curl http://localhost:8080/actuator/health
# {"status":"UP"}
```

정지와 정리는 이렇게 합니다.

```bash
docker compose down      # 컨테이너만 정리 (DB 데이터는 볼륨에 남음)
docker compose down -v   # 볼륨까지 삭제 (DB 초기화)
```

### 방법 2. 인프라만 컨테이너로, 앱은 IDE에서 (개발용)

```bash
docker compose up -d mysql redis
./gradlew bootRun
```

`application.yml`의 기본값이 `localhost`라서 별도 설정 없이 동작합니다.

### 동작 확인

```bash
curl -X POST http://localhost:8080/api/members/signup \
  -H "Content-Type: application/json" \
  -d '{"email":"test@test.com","password":"password123","nickname":"테스터"}'
```

---

## 이 프로젝트로 공부하는 법

### 코드를 읽는 순서

바깥에서 안으로, 쉬운 것에서 어려운 것으로 가는 순서입니다.

| 순서 | 파일 | 무엇을 볼 것인가 |
|---|---|---|
| 1 | `concert/entity/Concert.java` | JPA 엔티티의 기본. `@Id`, `@GeneratedValue`, `@Column` |
| 2 | `concert/entity/ConcertSchedule.java` | 연관관계(`@ManyToOne` + `LAZY`), `@Version`, `decreaseSeats()` |
| 3 | `concert/service/ConcertService.java` | 트랜잭션 경계. 클래스는 `readOnly`, 쓰기 메서드만 재선언 |
| 4 | `global/jwt/` 3개 파일 | 토큰 발급 → 필터에서 검증 → 실패 시 401 응답 |
| 5 | `global/config/SecurityConfig.java` | 어떤 경로가 공개이고 어떤 경로가 인증이 필요한지 |
| 6 | **`reservation/service/ReservationService.java`** | **이 프로젝트의 심장.** 좌석 차감 로직 두 가지 |
| 7 | `reservation/service/OptimisticReservationExecutor.java` | 재시도가 왜 트랜잭션 바깥에 있어야 하는가 |
| 8 | `global/lock/RedisLockManager.java` | 분산 락의 세 가지 원칙 |
| 9 | `src/test/.../ReservationConcurrencyTest.java` | 동시성 테스트를 어떻게 짜는가 |

### 커밋을 순서대로 따라가기

이 프로젝트의 진짜 내용은 **커밋 히스토리**에 있습니다. 각 커밋 메시지에 그 단계에서 측정한 수치와 판단 근거를 적어 두었습니다.

```bash
git log --reverse --oneline        # 처음부터 순서대로
git show 06678e1                   # 특정 커밋의 변경 내용과 메시지
```

| 커밋 | 내용 | 여기서 배울 것 |
|---|---|---|
| `4592c4f` | 프로젝트 초기 세팅 | Spring Boot + MySQL + Docker 기본 구성 |
| `16e8ba6` `c07bc54` | 엔티티 설계 | 대리키, 연관관계, 정규화 |
| `08eea76` | 공연/회차 API | 계층 구조, DTO, 예외 처리 |
| `34b2b29` | 회원 + JWT 인증 | 비밀번호 해시, 토큰 인증, 접근 제어 |
| `5917e28` | 예매 API (락 없음) | **일부러 결함을 남긴 상태** |
| `06678e1` | 동시성 테스트 추가 | **실패하는 테스트.** 문제를 수치로 증명 |
| `5c1bb6b` | 비관적 락 적용 | 문제 해결. 테스트가 초록불로 바뀜 |
| `ec67680` | 낙관적 락 추가 | 대안 구현과 비교 측정 |
| `f54c1aa` | Redis 분산 락 | 세 번째 방식과 3자 비교 |
| `460ac13` | HTTP 부하 테스트 | 실사용에 가까운 측정 |

`5917e28` → `06678e1` → `5c1bb6b` 세 개를 순서대로 보는 것이 이 프로젝트의 핵심 흐름입니다.

### 직접 실험해보기

**실험 1. 락을 없애면 정말 깨지는가**

`ReservationService.reserve()`에서 락을 빼고 테스트를 돌려 보세요.

```java
// 바꾸기 전
ConcertSchedule schedule = concertService.getScheduleEntityForUpdate(request.scheduleId());
// 바꾼 후 (락 없음)
ConcertSchedule schedule = concertService.getScheduleEntity(request.scheduleId());
```

```bash
./gradlew test --tests "*ReservationConcurrencyTest*"
```

데드락과 정합성 붕괴가 재현됩니다. 확인한 뒤 되돌려 놓으세요.

**실험 2. 경합 강도를 바꿔 보기**

`ReservationLoadTest`의 상수를 조절하면 결론이 달라집니다.

```java
private static final int TOTAL_SEATS = 100;
private static final int CONCURRENT_USERS = 300;
```

좌석을 1000석으로 늘리고 사용자를 100명으로 줄이면 **충돌이 거의 없는 상황**이 됩니다. 이때는 낙관적 락이 불리하지 않습니다. "낙관적 락이 느리다"가 아니라 **"충돌이 잦을 때 느리다"** 임을 직접 확인할 수 있습니다.

**실험 3. 데드락 리포트 직접 보기**

실험 1로 데드락을 재현한 직후 MySQL에 물어보세요.

```bash
docker exec ticketing-mysql mysql -uroot -proot -e "SHOW ENGINE INNODB STATUS\G" | sed -n '/LATEST DETECTED DEADLOCK/,/WE ROLL BACK/p'
```

어떤 트랜잭션이 어떤 락을 쥐고 무엇을 기다리다 죽었는지 그대로 나옵니다.

**실험 4. 전략을 바꿔가며 호출해 보기**

```bash
curl -X POST "http://localhost:8080/api/reservations?lockStrategy=OPTIMISTIC" \
  -H "Authorization: Bearer {토큰}" \
  -H "Content-Type: application/json" \
  -d '{"scheduleId":1,"count":1}'
```

`PESSIMISTIC` / `OPTIMISTIC` / `REDIS` 중에 고를 수 있습니다.

---

## 핵심: 동시성 문제와 해결 과정

### 1단계. 문제 — 락 없는 예매 코드는 어떻게 무너지는가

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

예상은 "재고가 음수가 된다"였지만, 실제로는 **초과 예매 이전에 서비스가 먼저 마비**됐습니다.

### 2단계. 원인 — InnoDB에게 직접 물어보기

추측 대신 MySQL에 물었습니다.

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

**데드락의 원인은 락 획득 순서**였습니다. JPA는 커밋 시점에 INSERT를 UPDATE보다 먼저 내보냅니다. 그래서 `reservation` INSERT가 외래키 확인을 위해 부모 행(`concert_schedule`)에 **S락**을 먼저 잡고, 뒤이은 좌석 UPDATE가 같은 행의 **X락**을 요구합니다. 모두가 S를 쥔 채 X를 기다리니 아무도 진행하지 못합니다.

```
트랜잭션 A:  [S락 획득] ────→ X락 요청 ──✗ (B가 S를 쥐고 있어 불가)
트랜잭션 B:  [S락 획득] ────→ X락 요청 ──✗ (A가 S를 쥐고 있어 불가)
                                  서로 영원히 대기 = 데드락
```

**Lost Update의 증거**는 리포트 안에 그대로 있었습니다. 서로 다른 두 트랜잭션이 똑같이 `remaining_seats=3`을 쓰려 하고 있습니다. 둘 다 차감 전 값을 읽고 각자 계산한 결과입니다.

### 3단계. 해결 — 세 가지 방식

| 방식 | 구현 | 핵심 아이디어 |
|---|---|---|
| **비관적 락** | `@Lock(PESSIMISTIC_WRITE)` → `SELECT ... FOR UPDATE` | 충돌을 전제하고 조회 시점부터 잠근다 |
| **낙관적 락** | `@Version` + 트랜잭션 밖 재시도 | 잠그지 않고 진행하되 커밋 때 검사한다 |
| **분산 락** | Redis `SET NX PX` + Lua 해제 | 조율을 DB 바깥으로 분리한다 |

세 방식 모두 정합성을 완전히 보장합니다. 중요한 것은 실패의 **성격**이 바뀐 점입니다.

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

### HTTP 부하 측정 (좌석 100석 / 동시 사용자 300명, 4회 반복)

톰캣·인증 필터·JSON 직렬화까지 포함한, 사용자가 체감하는 값에 가까운 측정입니다.

| 방식 | 성공 | 실패 | TPS | p50 | p95 | p99 |
|---|---|---|---|---|---|---|
| **비관적 락** | 100 | 200 | **276~340** | 704~960ms | 848~1065ms | 859~1074ms |
| 낙관적 락 | 100 | 200 | 59~65 | 4489~4898ms | 4608~5031ms | 4627~5058ms |
| Redis 분산 락 | 100 | 200 | 60~61 | 2585~2687ms | 4653~4755ms | 4844~4976ms |

세 방식 모두 300건 전부 정상 응답(`201` 100건 + `409` 200건)을 받았고, 초과 예매는 한 건도 없었습니다.

> **측정 환경에 대한 주의.** 위 수치는 로컬 Windows + Docker Desktop(WSL2)에서 같은 세션 내 4회 반복 측정한 값입니다.
> **절대값은 환경에 따라 크게 달라집니다.** 실제로 이전 측정 세션에서는 분산 락이 109~117 TPS로 나왔으나,
> Docker Desktop을 재시작한 뒤에는 코드 변경이 없었음에도 60 TPS 대로 일관되게 낮아졌습니다.
> 컨테이너 네트워크를 매 요청 왕복하는 분산 락이 호스트 환경 변화에 가장 민감했던 것으로 보입니다.
> **믿을 것은 절대값이 아니라 같은 조건에서의 상대 비교이며, 세 방식의 순위는 모든 세션에서 동일했습니다.**

### 결과 해석

**이 조건에서는 비관적 락이 가장 빠릅니다.** 나머지 두 방식 대비 약 5배의 처리량입니다.

낙관적 락과 분산 락은 처리량이 비슷하지만 성격이 다릅니다. 분산 락은 **중앙값이 낙관적 락의 절반**(2.6초 대 4.7초)으로, 대부분의 요청은 빠르게 처리됩니다. 다만 p95 이후로 꼬리가 길어져 전체 처리량에서는 차이가 사라집니다. 락을 얻기까지 순서를 기다리는 요청들이 뒤로 갈수록 누적되기 때문입니다.

교과서에는 흔히 "낙관적 락이 더 빠르다"고 쓰여 있지만, 그것은 **충돌이 드물 때**의 이야기입니다. 티켓 예매는 100명이 같은 행 하나를 두고 다투는 구조라 충돌이 기본값이고, 재시도가 490회까지 치솟으면서 그 대기 시간이 응답 시간에 그대로 얹힙니다.

분산 락이 가장 빠르지 않은 것도 자연스러운 결과입니다. 매 요청마다 Redis 왕복이 더해지는데, DB가 한 대인 지금 조건에서는 그 비용으로 얻는 것이 없습니다. 분산 락의 값어치는 **DB 커넥션을 점유하지 않는다**는 점과 **여러 서비스가 같은 자원을 두고 경합할 때** 드러납니다.

서비스 계층에서는 1.6~1.9배 차이였는데 HTTP에서는 5배까지 벌어졌습니다. 재시도 대기가 요청 하나를 오래 붙잡으면 그동안 톰캣 스레드도 함께 묶이기 때문입니다.

> **결론: 정답은 조건에 따라 다르며, 그 판단은 측정으로 해야 합니다.**

---

## 개념 노트

이 프로젝트를 이해하는 데 필요한 개념을 정리했습니다.

### 트랜잭션과 원자성

트랜잭션은 **전부 성공하거나 전부 실패해야 하는 작업 묶음**입니다. 예매는 "좌석 차감"과 "예매 기록 생성"이 한 묶음입니다. 좌석만 줄고 기록이 안 남으면 좌석이 증발합니다.

스프링에서는 `@Transactional`이 메서드 시작에서 트랜잭션을 열고 정상 반환 시 커밋, 예외 발생 시 롤백합니다.

```java
@Transactional(readOnly = true)   // 클래스 기본값: 읽기 전용
public class ConcertService {
    @Transactional                 // 쓰기 메서드만 덮어씀
    public ConcertResponse createConcert(...) { ... }
}
```

`readOnly = true`는 JPA가 변경 감지용 스냅샷을 만들지 않게 해 메모리와 CPU를 아낍니다.

### Race Condition과 Lost Update

**Race Condition(경쟁 상태)** — 여러 실행 흐름이 같은 데이터를 동시에 건드릴 때, 실행 순서에 따라 결과가 달라지는 상황입니다.

**Lost Update(갱신 손실)** — 그중에서도 "읽고 → 계산하고 → 쓰는" 과정이 겹쳐 한쪽의 갱신이 사라지는 현상입니다.

```
잔여석 10인 상태에서

A: 읽기(10) ──→ 계산(10-1=9) ──→ 쓰기(9)
B:    읽기(10) ──→ 계산(10-1=9) ──→ 쓰기(9)

2장이 팔렸는데 잔여석은 9. 차감 1건이 사라졌다.
```

이 구조를 **Read-Modify-Write**라고 부르며, 동시성 버그의 대표적인 패턴입니다.

### 락의 종류

**S락(Shared, 공유 락)** — 읽기 위한 락. 여러 트랜잭션이 동시에 가질 수 있습니다.
**X락(Exclusive, 배타 락)** — 쓰기 위한 락. 하나만 가질 수 있고 S락과도 공존할 수 없습니다.

| | S락 보유 중 | X락 보유 중 |
|---|---|---|
| 다른 S락 요청 | 허용 | 대기 |
| 다른 X락 요청 | 대기 | 대기 |

**비관적 락** — "충돌이 날 것"이라 가정하고 미리 잠급니다. `SELECT ... FOR UPDATE`가 조회 시점에 X락을 겁니다. 확실하지만 대기가 생깁니다.

**낙관적 락** — "충돌이 드물 것"이라 가정하고 잠그지 않습니다. 대신 버전 번호로 검사합니다.

```sql
UPDATE concert_schedule SET remaining_seats = 9, version = 4
WHERE id = 1 AND version = 3      -- 내가 읽은 버전이 그대로인가?
```

누가 먼저 바꿔 version이 올라갔으면 **0행이 수정**되고, JPA가 이를 감지해 예외를 던집니다.

**분산 락** — DB가 아닌 외부(Redis)에서 조율합니다. 서버가 여러 대이거나 DB 부하를 줄이고 싶을 때 씁니다.

### 데드락

둘 이상의 트랜잭션이 **서로가 가진 락을 기다리며** 아무도 진행하지 못하는 상태입니다. MySQL은 이를 감지하면 한쪽을 강제 롤백시킵니다(`Deadlock found when trying to get lock`).

데드락을 없애는 가장 확실한 방법은 **모든 트랜잭션이 같은 순서로 락을 잡게 하는 것**입니다. 이 프로젝트에서 비관적 락을 적용하자 데드락이 사라진 이유가 바로 이것입니다.

### JPA의 쓰기 순서

JPA는 커밋 시점에 쌓아 둔 변경을 한꺼번에 내보내는데, **INSERT를 UPDATE보다 먼저** 실행합니다. 이 순서가 이 프로젝트에서 데드락의 원인이 되었습니다.

강제로 순서를 바꾸려면 원하는 시점에 `flush()`를 호출합니다.

```java
schedule.decreaseSeats(count);
entityManager.flush();          // UPDATE를 지금 내보낸다
reservationRepository.save(reservation);   // INSERT는 그 뒤
```

### 스프링 트랜잭션과 프록시

스프링은 `@Transactional`을 **프록시 객체**로 구현합니다. 외부에서 빈을 호출하면 프록시가 가로채 트랜잭션을 열어 줍니다.

여기서 두 가지 함정이 나옵니다.

1. **자기 호출(self-invocation)은 프록시를 거치지 않습니다.** 같은 클래스 안에서 `this.someMethod()`로 부르면 `@Transactional`이 아예 동작하지 않습니다.
2. **롤백된 트랜잭션 안에서 재시도해도 소용없습니다.** 새 트랜잭션을 열려면 호출이 트랜잭션 바깥에서 시작되어야 합니다.

그래서 재시도 로직은 별도 빈(`OptimisticReservationExecutor`)에 두고, 그 클래스에는 `@Transactional`을 붙이지 않았습니다.

### JWT

서버가 상태를 갖지 않는 토큰 기반 인증입니다. 점 두 개로 나뉜 세 부분(`헤더.페이로드.서명`)으로 구성됩니다.

```
eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiJpdUB0ZXN0LmNvbSIsImV4cCI6...}.JpjPyQrv5NNx...
      헤더                      페이로드                          서명
```

페이로드는 **암호화가 아니라 인코딩**이라 누구나 열어볼 수 있습니다. 비밀번호 같은 민감 정보를 넣으면 안 됩니다. 서명이 있어 **내용을 위조하면 검증에 실패**합니다.

이 프로젝트에서는 `sub`에 이메일을 담고, 필터가 매 요청마다 서명을 검증해 `SecurityContext`에 인증 정보를 심습니다.

---

## 구현에서 주의한 것들

### 낙관적 락: `@Version`만으로는 데드락이 사라지지 않았다

`@Version`을 붙였는데도 첫 측정에서 **성공 8 / 데드락 92**로 락 없을 때와 동일한 결과가 나왔습니다.

`@Version`은 Lost Update를 막는 장치일 뿐 **락 획득 순서를 바꾸지 않습니다.** INSERT가 UPDATE보다 먼저 나가는 구조는 그대로였습니다. 좌석 차감 직후 `flush()`로 UPDATE를 먼저 내보내 X락을 선점하게 하자 데드락이 사라졌습니다.

### 낙관적 락: 재시도는 트랜잭션 바깥에 있어야 한다

충돌은 커밋 시점에 발생하고, 그때 트랜잭션은 이미 롤백이 확정된 상태입니다. 같은 트랜잭션 안에서 재시도해도 소용이 없습니다. 또 같은 클래스 안의 자기 호출은 프록시를 거치지 않아 `@Transactional`이 동작하지 않습니다.

그래서 재시도는 `OptimisticReservationExecutor`라는 **별도 빈**이 담당하며, 이 클래스에는 `@Transactional`을 붙이지 않습니다.

### 분산 락: TTL, 소유자 확인, 락 범위

Redisson 같은 라이브러리 대신 직접 구현했습니다. 다음 세 가지를 이해하는 것이 목적이었습니다.

**① TTL은 필수입니다.** 락을 잡은 서버가 죽으면 키를 지워 줄 주체가 없습니다. TTL이 없으면 해당 회차는 영구히 예매 불가가 됩니다.

**② 해제할 때 소유자를 확인해야 합니다.** A의 처리가 길어져 TTL이 먼저 만료되고 그 틈에 B가 락을 잡았는데 A가 뒤늦게 `DEL`을 호출하면 B의 락을 지워 버립니다. 값에 UUID 토큰을 넣고, 확인과 삭제를 Lua 스크립트로 원자 실행합니다.

```lua
if redis.call('get', KEYS[1]) == ARGV[1] then
    return redis.call('del', KEYS[1])
else
    return 0
end
```

`GET` 후 `DEL`을 따로 호출하면 그 사이에 또 만료될 수 있습니다.

**③ 락의 범위가 트랜잭션보다 넓어야 합니다.**

```
[올바름]  락 획득 → 트랜잭션 시작 → 좌석 차감 → 커밋 → 락 해제
[틀림]    트랜잭션 시작 → 락 획득 → 좌석 차감 → 락 해제 → 커밋
                                                    ↑ 이 틈에 다음 요청이
                                                      커밋 전 좌석 수를 읽음
```

틀린 쪽은 락을 걸었는데도 초과 예매가 발생합니다.

### 보안: 로그인 실패 메시지를 구분하지 않는다

"없는 이메일"과 "틀린 비밀번호"에 같은 401 메시지를 반환합니다. 구분해서 알려주면 공격자가 특정 이메일의 가입 여부를 알아낼 수 있습니다(계정 열거 공격).

### 설정 외부화

DB 주소, 비밀번호, JWT 시크릿을 모두 `${환경변수:기본값}` 형태로 뺐습니다. 기본값은 로컬 개발용이라 IDE에서 그냥 실행해도 동작하고, 컨테이너에서는 `docker-compose.yml`이 값을 주입합니다.

**JWT 시크릿이 유출되면 누구나 임의의 사용자로 위조한 토큰을 만들 수 있습니다.** 실제 배포에서는 반드시 비밀 관리 도구로 주입해야 합니다.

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

**공연과 회차를 나눈 이유.** "아이유 콘서트"가 3회차로 열린다면 제목·아티스트·장소는 같고 날짜와 잔여석만 다릅니다. 한 테이블에 두면 같은 정보가 3번 중복 저장됩니다.

**좌석을 지정석이 아니라 잔여 수량으로 설계한 이유.** 지정석은 `UNIQUE` 제약만으로 중복이 막혀 동시성 문제가 드러나지 않습니다. 잔여 수량 차감은 전형적인 Read-Modify-Write 구조라 이 프로젝트의 주제를 다루기에 적합합니다.

**기본키는 모두 대리키(`AUTO_INCREMENT`)입니다.** 기본키는 변하면 안 되는데, 이메일이나 공연 제목 같은 의미 있는 값은 언제든 바뀔 수 있기 때문입니다. 이메일은 대신 `UNIQUE` 제약을 걸었습니다.

**`totalPrice`는 예매 시점 가격으로 계산해 저장합니다.** 이후 공연 가격이 바뀌어도 이미 발생한 결제 금액은 변하지 않아야 하기 때문입니다.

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

예매 요청은 `?lockStrategy=PESSIMISTIC|OPTIMISTIC|REDIS`로 동시성 제어 방식을 고를 수 있습니다. 세 방식을 같은 조건에서 비교하기 위해 열어 둔 파라미터이며, 생략하면 `PESSIMISTIC`이 사용됩니다.

### 오류 응답

```json
{ "status": 409, "message": "잔여 좌석이 부족합니다. 남은 좌석=0, 요청 매수=1" }
```

| 코드 | 사용 상황 |
|---|---|
| 400 | 입력값 검증 실패 |
| 401 | 인증 실패 |
| 403 | 타인의 예매에 접근 |
| 404 | 대상 없음 |
| 409 | 좌석 부족, 중복 취소, 락 획득 실패 |

---

## 테스트

```bash
./gradlew test        # 단위 · 통합 테스트 (동시성 테스트 3종 포함)
./gradlew loadTest    # HTTP 부하 테스트
```

부하 테스트는 수십 초가 걸려 `@Tag("load")`로 분리했습니다. 두 명령 모두 MySQL과 Redis가 떠 있어야 합니다.

| 테스트 | 내용 |
|---|---|
| `ReservationConcurrencyTest` | 비관적 락 — 10석에 100명 동시 요청 |
| `ReservationOptimisticLockTest` | 낙관적 락 — 동일 조건 + 재시도 횟수 측정 |
| `ReservationRedisLockTest` | 분산 락 — 동일 조건 + 락 키 잔존 검증 |
| `ReservationLoadTest` | HTTP 부하 — TPS 및 응답 시간 분포 측정 |

### 동시성 테스트를 짜는 법

반복문으로 스레드를 만들기만 하면 **먼저 만들어진 스레드가 이미 작업을 끝내 버려** 동시성 문제가 드러나지 않습니다. `CountDownLatch` 세 개로 모두를 출발선에 세운 뒤 한 번에 출발시킵니다.

```java
CountDownLatch ready = new CountDownLatch(THREAD_COUNT);  // 전원 준비 대기
CountDownLatch start = new CountDownLatch(1);             // 출발 신호탄
CountDownLatch done  = new CountDownLatch(THREAD_COUNT);  // 전원 종료 대기

// 각 스레드
ready.countDown();
start.await();        // 여기서 전원이 멈춰 서서 신호를 기다린다
// ... 작업 ...
done.countDown();

// 메인
ready.await();        // 전원이 출발선에 설 때까지
start.countDown();    // 탕!
done.await();         // 전원이 끝날 때까지
```

**스레드 풀 크기는 반드시 요청 수 이상**이어야 합니다. 풀이 작으면 자리를 못 잡은 작업이 시작조차 못 해 `ready`가 0에 도달하지 못하고 교착에 빠집니다.

또 실패를 **개수만 세면 안 됩니다.** "좌석이 없어서" 실패한 것과 "데드락으로" 실패한 것은 완전히 다른 이야기입니다. 이 프로젝트의 테스트는 예외 종류별로 집계해 출력합니다.

### CI

`.github/workflows/ci.yml`이 `main` 브랜치 푸시와 PR마다 실행됩니다.

- MySQL 8.0과 Redis 7을 **서비스 컨테이너로 띄우고** 실제 DB를 상대로 테스트합니다. 동시성이 주제인데 H2 같은 인메모리 DB로 바꾸면 락 동작이 달라져 검증 의미가 사라집니다.
- 테스트 통과 후 Docker 이미지 빌드까지 확인합니다.
- 테스트 리포트는 실패했을 때도 아티팩트로 올라갑니다.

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
│   ├── service       ReservationService                 좌석 차감 (핵심)
│   │                 ReservationFacade                  전략 분기
│   │                 OptimisticReservationExecutor      낙관적 락 재시도
│   │                 RedisLockReservationExecutor       분산 락
│   └── ...
└── global
    ├── jwt           JwtProvider, JwtAuthenticationFilter, EntryPoint
    ├── lock          RedisLockManager
    ├── config        SecurityConfig
    └── exception     GlobalExceptionHandler
```

이전 프로젝트에서는 `controller` / `service` / `repository`로 나누는 **계층형** 구조를 썼습니다. 도메인이 늘어나면 "예매 기능을 고쳐라"라는 요청 하나에 여러 폴더를 오가야 해서, 이번에는 도메인형으로 바꿨습니다.

---

## 트러블슈팅 기록

개발하며 실제로 막혔던 지점들입니다. 같은 실수를 반복하지 않기 위해 남깁니다.

### 동시성 테스트가 10분 넘게 멈췄다

스레드 풀 크기(32)가 `CountDownLatch` 대기 수(100)보다 작아서 생긴 교착이었습니다. 풀에 자리가 32개뿐이니 33번째부터는 시작조차 못 하고, 먼저 들어간 32개는 출발 신호를 기다립니다. **풀 크기를 요청 수 이상으로** 맞추고 `await`에 타임아웃을 걸어 해결했습니다.

### `@Version`을 붙였는데 데드락이 그대로였다

`@Version`은 Lost Update를 막을 뿐 락 획득 순서를 바꾸지 않습니다. `flush()`로 UPDATE를 INSERT보다 먼저 내보내 해결했습니다.

### 재시도가 한 번도 실행되지 않았다

`EntityManager.flush()`를 직접 호출하면 스프링의 예외 변환 계층을 거치지 않아 하이버네이트 원본 예외(`StaleObjectStateException`)가 올라옵니다. 스프링 타입(`OptimisticLockingFailureException`)만 잡고 있어서 재시도가 동작하지 않았습니다. 세 계층의 예외 타입을 모두 인식하도록 고쳤습니다.

### 부하 테스트에서 일부 요청이 ConnectException으로 실패했다

톰캣 기본값(`threads.max=200` + `accept-count=100`)이 동시 300 요청의 수용 한계에 걸린 것이었습니다. **측정 대상이 아닌 요소가 병목이 되면 비교가 오염됩니다.** 수용량을 늘려 재측정했고, 응답을 못 받은 요청의 예외를 기록하도록 테스트도 고쳤습니다. 개수만 세면 이런 오염을 알아채지 못합니다.

### 한글 JSON 요청이 400으로 실패했다

PowerShell 5.1은 `.ps1` 파일에 BOM이 없으면 UTF-8을 CP949로 잘못 읽습니다. 테스트 스크립트를 **UTF-8 BOM 포함**으로 저장해 해결했습니다. 서버 문제가 아니었습니다.

```powershell
[IO.File]::WriteAllText($path, $content, (New-Object Text.UTF8Encoding($true)))
```

### MySQL 조회 시 한글이 `???`로 보였다

저장은 정상이고 콘솔 표시만 깨진 것이었습니다.

```bash
docker exec ticketing-mysql mysql --default-character-set=utf8mb4 -uticketing -pticketing -e "..." ticketing
```

---

## 용어 사전

| 용어 | 뜻 |
|---|---|
| **Race Condition** | 실행 순서에 따라 결과가 달라지는 상황 |
| **Lost Update** | 읽고-계산하고-쓰는 과정이 겹쳐 한쪽 갱신이 사라지는 현상 |
| **Read-Modify-Write** | 읽고 → 계산하고 → 쓰는 구조. 동시성 버그의 대표 패턴 |
| **S락 / X락** | 공유 락(읽기) / 배타 락(쓰기) |
| **데드락** | 서로가 가진 락을 기다려 아무도 진행 못 하는 상태 |
| **비관적 락** | 충돌을 전제하고 미리 잠그는 방식 |
| **낙관적 락** | 잠그지 않고 진행 후 버전으로 충돌을 검사하는 방식 |
| **분산 락** | DB 바깥(Redis 등)에서 조율하는 락 |
| **TTL** | Time To Live. 자동 만료 시간 |
| **TPS** | Transactions Per Second. 초당 처리 건수 |
| **p50 / p95 / p99** | 응답 시간 분포. p99는 "가장 느린 1%를 제외한 최댓값" |
| **대리키** | 식별만을 위해 만든 의미 없는 키(AUTO_INCREMENT) |
| **N+1 문제** | 목록 조회 1번 + 각 항목마다 추가 조회 N번이 발생하는 성능 문제 |

---

## 앞으로 할 것

- 좌석 지정 예매로 확장 (현재는 잔여 수량 차감 방식)
- 대기열 도입 — 지금은 락을 얻지 못하면 실패하지만, 순번을 부여해 공정성을 보장하는 방식 검토
- 조회 성능 개선 — 페이징, 인덱스 설계, N+1 문제 해결
- 클라우드 배포 및 다중 인스턴스 환경에서 분산 락 재측정

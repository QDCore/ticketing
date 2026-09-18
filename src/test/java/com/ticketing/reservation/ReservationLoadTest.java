package com.ticketing.reservation;

import com.ticketing.concert.entity.Concert;
import com.ticketing.concert.entity.ConcertSchedule;
import com.ticketing.concert.repository.ConcertRepository;
import com.ticketing.concert.repository.ConcertScheduleRepository;
import com.ticketing.global.jwt.JwtProvider;
import com.ticketing.member.entity.Member;
import com.ticketing.member.repository.MemberRepository;
import com.ticketing.reservation.entity.ReservationStatus;
import com.ticketing.reservation.repository.ReservationRepository;
import com.ticketing.reservation.service.LockStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 부하 테스트.
 *
 * 4~7단계 테스트는 서비스 메서드를 직접 호출했기 때문에 톰캣, 인증 필터, JSON 직렬화 비용이 빠져 있다.
 * 여기서는 실제 서버를 띄우고 HTTP로 때려서 사용자가 체감하는 값에 가깝게 측정한다.
 *
 * 세 방식을 같은 조건에서 차례로 돌리고 처리량과 응답 시간 분포를 비교한다.
 *
 * 실행 시간이 길어 일반 test 태스크에서는 제외했다. 실행하려면:
 *   ./gradlew loadTest
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Tag("load")
@DisplayName("예매 부하 테스트")
class ReservationLoadTest {

    private static final int TOTAL_SEATS = 100;
    private static final int CONCURRENT_USERS = 300;

    @LocalServerPort
    private int port;

    @Autowired
    private ConcertRepository concertRepository;
    @Autowired
    private ConcertScheduleRepository concertScheduleRepository;
    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private ReservationRepository reservationRepository;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private JwtProvider jwtProvider;

    @Test
    @DisplayName("세 가지 동시성 제어 방식의 처리량과 응답 시간 비교")
    void 세_방식의_부하_특성을_비교한다() throws Exception {
        List<Result> results = new ArrayList<>();

        // 첫 측정이 불리해지지 않도록 워밍업을 한 번 돌린다.
        // JIT 컴파일, 커넥션 풀 생성, 하이버네이트 쿼리 플랜 캐시가 첫 실행에 몰리기 때문이다.
        runScenario(LockStrategy.PESSIMISTIC, true);

        for (LockStrategy strategy : LockStrategy.values()) {
            results.add(runScenario(strategy, false));
        }

        printReport(results);

        for (Result r : results) {
            assertThat(r.successCount)
                    .as("%s: 좌석 수만큼만 성공해야 한다", r.strategy)
                    .isEqualTo(TOTAL_SEATS);
            assertThat(r.soldCount)
                    .as("%s: 발행 티켓이 좌석 수를 넘으면 안 된다", r.strategy)
                    .isEqualTo(TOTAL_SEATS);
            assertThat(r.remainingSeats)
                    .as("%s: 잔여 좌석은 0이어야 한다", r.strategy)
                    .isZero();
        }
    }

    private Result runScenario(LockStrategy strategy, boolean warmUp) throws Exception {
        Long scheduleId = resetData();
        List<String> tokens = IntStream.range(0, CONCURRENT_USERS)
                .mapToObj(i -> jwtProvider.createToken("user" + i + "@test.com"))
                .toList();

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        URI uri = URI.create("http://localhost:" + port + "/api/reservations?lockStrategy=" + strategy);
        String body = "{\"scheduleId\":" + scheduleId + ",\"count\":1}";

        CountDownLatch ready = new CountDownLatch(CONCURRENT_USERS);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(CONCURRENT_USERS);

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();
        Map<Integer, AtomicInteger> statusCounts = new ConcurrentHashMap<>();
        Map<String, AtomicInteger> transportErrors = new ConcurrentHashMap<>();
        long[] latenciesNanos = new long[CONCURRENT_USERS];

        // 가상 스레드는 OS 스레드를 점유하지 않으므로 부하 생성기로 쓰기 좋다.
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < CONCURRENT_USERS; i++) {
                final int index = i;
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();

                        HttpRequest request = HttpRequest.newBuilder(uri)
                                .header("Content-Type", "application/json")
                                .header("Authorization", "Bearer " + tokens.get(index))
                                .timeout(Duration.ofSeconds(60))
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .build();

                        long began = System.nanoTime();
                        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                        latenciesNanos[index] = System.nanoTime() - began;

                        statusCounts.computeIfAbsent(response.statusCode(), k -> new AtomicInteger())
                                .incrementAndGet();

                        if (response.statusCode() == 201) {
                            successCount.incrementAndGet();
                        } else {
                            failureCount.incrementAndGet();
                        }
                    } catch (IOException | InterruptedException e) {
                        failureCount.incrementAndGet();
                        statusCounts.computeIfAbsent(-1, k -> new AtomicInteger()).incrementAndGet();
                        // 응답을 못 받은 요청은 원인을 남겨야 한다.
                        // 그냥 세기만 하면 측정값에 섞인 오류를 알아채지 못한다.
                        transportErrors.computeIfAbsent(
                                e.getClass().getSimpleName() + " : " + e.getMessage(),
                                k -> new AtomicInteger()).incrementAndGet();
                    } finally {
                        done.countDown();
                    }
                });
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();

            long startedAt = System.nanoTime();
            start.countDown();

            assertThat(done.await(180, TimeUnit.SECONDS))
                    .as("%s: 모든 요청이 180초 안에 끝나야 한다", strategy)
                    .isTrue();

            long elapsedNanos = System.nanoTime() - startedAt;

            int remainingSeats = concertScheduleRepository.findById(scheduleId).orElseThrow().getRemainingSeats();
            long soldCount = reservationRepository.countByScheduleIdAndStatus(scheduleId, ReservationStatus.RESERVED);

            Result result = new Result(
                    strategy,
                    successCount.get(),
                    failureCount.get(),
                    remainingSeats,
                    soldCount,
                    elapsedNanos / 1_000_000,
                    percentiles(latenciesNanos),
                    statusCounts);

            if (!warmUp) {
                System.out.printf("  [%s] 완료 - 성공 %d / 실패 %d / %d ms%n",
                        strategy, result.successCount, result.failureCount, result.elapsedMillis);
                transportErrors.forEach((msg, count) ->
                        System.out.printf("      전송 오류 %d건: %s%n", count.get(), msg));
            }
            return result;
        }
    }

    /**
     * 각 방식이 같은 출발선에서 시작하도록 데이터를 초기화한다.
     * 앞 시나리오가 남긴 예매 내역이 있으면 뒤 시나리오는 이미 매진된 상태에서 시작해 버린다.
     */
    private Long resetData() {
        reservationRepository.deleteAllInBatch();
        concertScheduleRepository.deleteAllInBatch();
        concertRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();

        Concert concert = concertRepository.save(
                new Concert("아이유 콘서트", "아이유", "올림픽공원 체조경기장", "부하 테스트용"));

        ConcertSchedule schedule = concertScheduleRepository.save(
                new ConcertSchedule(concert, LocalDateTime.now().plusMonths(2), TOTAL_SEATS, 150_000));

        IntStream.range(0, CONCURRENT_USERS).forEach(i ->
                memberRepository.save(new Member("user" + i + "@test.com", "encoded-password", "user" + i)));

        redisTemplate.delete("lock:schedule:" + schedule.getId());
        return schedule.getId();
    }

    private long[] percentiles(long[] latenciesNanos) {
        long[] sorted = latenciesNanos.clone();
        Arrays.sort(sorted);
        return new long[]{
                sorted[(int) (sorted.length * 0.50)] / 1_000_000,
                sorted[(int) (sorted.length * 0.95)] / 1_000_000,
                sorted[(int) (sorted.length * 0.99)] / 1_000_000,
                sorted[sorted.length - 1] / 1_000_000
        };
    }

    private void printReport(List<Result> results) {
        System.out.println("""

                ================== HTTP 부하 테스트 결과 ==================
                좌석 %d석 / 동시 사용자 %d명 / 1인 1매 요청
                """.formatted(TOTAL_SEATS, CONCURRENT_USERS));

        System.out.printf("%-12s %8s %8s %8s %10s %8s %8s %8s %8s%n",
                "방식", "성공", "실패", "잔여석", "TPS", "p50", "p95", "p99", "max");
        System.out.println("-".repeat(88));

        for (Result r : results) {
            double tps = r.elapsedMillis == 0 ? 0 : CONCURRENT_USERS * 1000.0 / r.elapsedMillis;
            System.out.printf("%-12s %8d %8d %8d %10.1f %6dms %6dms %6dms %6dms%n",
                    r.strategy, r.successCount, r.failureCount, r.remainingSeats,
                    tps, r.percentiles[0], r.percentiles[1], r.percentiles[2], r.percentiles[3]);
        }

        System.out.println("-".repeat(88));
        for (Result r : results) {
            System.out.printf("  %-12s 총 소요 %5d ms, 응답 코드 %s%n",
                    r.strategy, r.elapsedMillis, r.statusCounts);
        }
        System.out.println("==========================================================\n");
    }

    private record Result(
            LockStrategy strategy,
            int successCount,
            int failureCount,
            int remainingSeats,
            long soldCount,
            long elapsedMillis,
            long[] percentiles,
            Map<Integer, AtomicInteger> statusCounts) {
    }
}

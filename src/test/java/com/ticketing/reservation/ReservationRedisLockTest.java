package com.ticketing.reservation;

import com.ticketing.concert.entity.Concert;
import com.ticketing.concert.entity.ConcertSchedule;
import com.ticketing.concert.repository.ConcertRepository;
import com.ticketing.concert.repository.ConcertScheduleRepository;
import com.ticketing.member.entity.Member;
import com.ticketing.member.repository.MemberRepository;
import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.entity.ReservationStatus;
import com.ticketing.reservation.repository.ReservationRepository;
import com.ticketing.reservation.service.RedisLockReservationExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;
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
 * Redis 분산 락 방식의 동시성 테스트.
 *
 * 조건은 비관적 락·낙관적 락 테스트와 완전히 동일하다. (10석 / 100명 동시 요청)
 */
@SpringBootTest
@DisplayName("예매 동시성 테스트 - Redis 분산 락")
class ReservationRedisLockTest {

    private static final int TOTAL_SEATS = 10;
    private static final int THREAD_COUNT = 100;

    @Autowired
    private RedisLockReservationExecutor redisLockReservationExecutor;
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

    private Long scheduleId;
    private List<String> emails;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAllInBatch();
        concertScheduleRepository.deleteAllInBatch();
        concertRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();

        Concert concert = concertRepository.save(
                new Concert("아이유 콘서트", "아이유", "올림픽공원 체조경기장", "동시성 테스트용"));

        ConcertSchedule schedule = concertScheduleRepository.save(
                new ConcertSchedule(concert, LocalDateTime.now().plusMonths(2), TOTAL_SEATS, 150_000));
        this.scheduleId = schedule.getId();

        this.emails = IntStream.range(0, THREAD_COUNT)
                .mapToObj(i -> "user" + i + "@test.com")
                .toList();

        IntStream.range(0, THREAD_COUNT).forEach(i ->
                memberRepository.save(new Member(emails.get(i), "encoded-password", "user" + i)));

        redisTemplate.delete("lock:schedule:" + scheduleId);
    }

    @Test
    @DisplayName("좌석 10석에 100명이 동시에 예매해도 10명만 성공해야 한다")
    void 분산락으로도_초과예매가_발생하지_않아야_한다() throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);

        CountDownLatch ready = new CountDownLatch(THREAD_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(THREAD_COUNT);

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();
        Map<String, AtomicInteger> failureReasons = new ConcurrentHashMap<>();

        for (String email : emails) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    redisLockReservationExecutor.reserve(
                            email, new ReservationCreateRequest(scheduleId, 1));
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                    Throwable root = e;
                    while (root.getCause() != null && root.getCause() != root) {
                        root = root.getCause();
                    }
                    failureReasons
                            .computeIfAbsent(root.getClass().getSimpleName() + " : " + root.getMessage(),
                                    k -> new AtomicInteger())
                            .incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(30, TimeUnit.SECONDS)).as("모든 스레드가 출발선에 서야 한다").isTrue();

        long startedAt = System.currentTimeMillis();
        start.countDown();

        assertThat(done.await(120, TimeUnit.SECONDS)).as("모든 요청이 120초 안에 끝나야 한다").isTrue();
        long elapsedMs = System.currentTimeMillis() - startedAt;

        executor.shutdown();

        int remainingSeats = concertScheduleRepository.findById(scheduleId).orElseThrow().getRemainingSeats();
        long soldCount = reservationRepository.countByScheduleIdAndStatus(scheduleId, ReservationStatus.RESERVED);
        Boolean lockLeft = redisTemplate.hasKey("lock:schedule:" + scheduleId);

        System.out.println("""

                ==== 동시성 테스트 결과 (Redis 분산 락) ====
                총 좌석 수      : %d
                동시 요청 수    : %d
                예매 성공       : %d
                예매 실패       : %d
                DB 잔여 좌석    : %d      (기대값 0)
                실제 발행 티켓  : %d      (기대값 %d)
                소요 시간       : %d ms
                락 키 잔존      : %s      (기대값 false)
                ==========================================
                """.formatted(
                TOTAL_SEATS, THREAD_COUNT,
                successCount.get(), failureCount.get(),
                remainingSeats,
                soldCount, TOTAL_SEATS,
                elapsedMs, lockLeft));

        System.out.println("---------- 실패 사유별 집계 ----------");
        failureReasons.entrySet().stream()
                .sorted((a, b) -> b.getValue().get() - a.getValue().get())
                .forEach(e -> System.out.printf("  %3d건  %s%n", e.getValue().get(), truncate(e.getKey())));
        System.out.println("-------------------------------------\n");

        assertThat(successCount.get())
                .as("좌석이 10석이므로 10명만 성공해야 한다")
                .isEqualTo(TOTAL_SEATS);

        assertThat(soldCount)
                .as("발행된 티켓이 좌석 수를 넘으면 안 된다")
                .isEqualTo(TOTAL_SEATS);

        assertThat(remainingSeats)
                .as("10석이 모두 팔렸으므로 잔여 좌석은 0이어야 한다")
                .isZero();

        assertThat(lockLeft)
                .as("모든 요청이 끝났으므로 락 키가 남아 있으면 안 된다")
                .isFalse();
    }

    private static String truncate(String s) {
        if (s == null) {
            return "null";
        }
        String oneLine = s.replaceAll("\\s+", " ");
        return oneLine.length() > 150 ? oneLine.substring(0, 150) + " ..." : oneLine;
    }
}

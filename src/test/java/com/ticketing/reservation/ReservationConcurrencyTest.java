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
import com.ticketing.reservation.service.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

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
 * 예매 동시성 테스트 - 비관적 락.
 *
 * 좌석은 10석뿐인데 100명이 "동시에" 1매씩 예매를 시도한다.
 * 올바른 시스템이라면 10명만 성공하고 90명은 실패해야 한다.
 *
 * 이 테스트는 처음 작성했을 때(커밋 06678e1) 실패했다. 당시 측정값은
 * 성공 8 / 실패 92(전부 MySQL Deadlock), 잔여 3 + 발행 8 = 11 로 정합성이 깨져 있었다.
 * ReservationService.reserve()에 비관적 락을 적용한 뒤부터 통과한다.
 */
@SpringBootTest
@DisplayName("예매 동시성 테스트 - 비관적 락")
class ReservationConcurrencyTest {

    private static final int TOTAL_SEATS = 10;
    private static final int THREAD_COUNT = 100;

    @Autowired
    private ReservationService reservationService;
    @Autowired
    private ConcertRepository concertRepository;
    @Autowired
    private ConcertScheduleRepository concertScheduleRepository;
    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private ReservationRepository reservationRepository;

    private Long scheduleId;
    private List<String> emails;

    @BeforeEach
    void setUp() {
        // 자식 테이블부터 지워야 외래키 제약에 걸리지 않는다.
        reservationRepository.deleteAllInBatch();
        concertScheduleRepository.deleteAllInBatch();
        concertRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();

        Concert concert = concertRepository.save(
                new Concert("아이유 콘서트", "아이유", "올림픽공원 체조경기장", "동시성 테스트용"));

        ConcertSchedule schedule = concertScheduleRepository.save(
                new ConcertSchedule(concert, LocalDateTime.now().plusMonths(2), TOTAL_SEATS, 150_000));
        this.scheduleId = schedule.getId();

        // 100명의 서로 다른 회원을 만든다. (같은 사람이 100번 누르는 상황이 아니라 100명이 몰리는 상황)
        this.emails = IntStream.range(0, THREAD_COUNT)
                .mapToObj(i -> "user" + i + "@test.com")
                .toList();

        emails.forEach(email ->
                memberRepository.save(new Member(email, "encoded-password", "user" + emails.indexOf(email))));
    }

    @Test
    @DisplayName("좌석 10석에 100명이 동시에 예매해도 10명만 성공해야 한다")
    void 초과예매가_발생하지_않아야_한다() throws InterruptedException {
        // 풀 크기는 반드시 요청 수 이상이어야 한다.
        // 더 작게 잡으면 앞선 스레드들이 start 신호를 기다리는 사이 나머지가 아예 시작조차 못 해
        // ready 래치가 0에 도달하지 못하고 교착 상태에 빠진다.
        ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);

        CountDownLatch ready = new CountDownLatch(THREAD_COUNT);   // 전원 준비 완료 대기
        CountDownLatch start = new CountDownLatch(1);              // 출발 신호탄
        CountDownLatch done = new CountDownLatch(THREAD_COUNT);    // 전원 종료 대기

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();

        // 실패를 그냥 세기만 하면 "왜" 실패했는지 알 수 없다.
        // 좌석 부족으로 실패한 것과 DB 락 충돌로 실패한 것은 완전히 다른 이야기이므로 구분해서 기록한다.
        Map<String, AtomicInteger> failureReasons = new ConcurrentHashMap<>();

        for (String email : emails) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();   // 여기서 전원이 멈춰 서서 신호를 기다린다
                    reservationService.reserve(email, new ReservationCreateRequest(scheduleId, 1));
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                    Throwable root = e;
                    while (root.getCause() != null) {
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

        // 타임아웃을 주어, 문제가 생겨도 테스트가 영원히 매달리지 않게 한다.
        assertThat(ready.await(30, TimeUnit.SECONDS))
                .as("모든 스레드가 출발선에 서야 한다")
                .isTrue();

        long startedAt = System.currentTimeMillis();
        start.countDown();   // 탕! 동시에 출발

        assertThat(done.await(60, TimeUnit.SECONDS))
                .as("모든 요청이 60초 안에 끝나야 한다")
                .isTrue();
        long elapsedMs = System.currentTimeMillis() - startedAt;

        executor.shutdown();

        int remainingSeats = concertScheduleRepository.findById(scheduleId).orElseThrow().getRemainingSeats();
        long soldCount = reservationRepository.countByScheduleIdAndStatus(scheduleId, ReservationStatus.RESERVED);

        System.out.println("""

                ========== 동시성 테스트 결과 ==========
                총 좌석 수      : %d
                동시 요청 수    : %d
                예매 성공       : %d
                예매 실패       : %d
                DB 잔여 좌석    : %d      (기대값 0)
                실제 발행 티켓  : %d      (기대값 %d)
                초과 발행       : %d 매
                소요 시간       : %d ms
                =====================================
                """.formatted(
                TOTAL_SEATS, THREAD_COUNT,
                successCount.get(), failureCount.get(),
                remainingSeats,
                soldCount, TOTAL_SEATS,
                Math.max(0, soldCount - TOTAL_SEATS),
                elapsedMs));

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
    }

    private static String truncate(String s) {
        if (s == null) {
            return "null";
        }
        String oneLine = s.replaceAll("\\s+", " ");
        return oneLine.length() > 150 ? oneLine.substring(0, 150) + " ..." : oneLine;
    }
}

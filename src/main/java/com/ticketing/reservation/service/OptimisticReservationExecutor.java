package com.ticketing.reservation.service;

import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
import com.ticketing.reservation.exception.ReservationConflictException;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import org.hibernate.StaleObjectStateException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 낙관적 락 충돌 시 재시도를 담당한다.
 *
 * 왜 ReservationService 안에 두지 않고 별도 빈으로 뺐는가?
 *
 * 1) 트랜잭션 경계 문제
 *    낙관적 락 충돌은 커밋 시점에 터진다. 그 시점에 트랜잭션은 이미 롤백이 확정된 상태라
 *    같은 트랜잭션 안에서 다시 시도해도 의미가 없다. 재시도는 반드시 트랜잭션을 새로 열어야 하고,
 *    그러려면 호출이 트랜잭션 "바깥"에서 시작되어야 한다.
 *
 * 2) 스프링 프록시 문제
 *    같은 클래스 안에서 자기 메서드를 호출하면(self-invocation) 프록시를 거치지 않아
 *    @Transactional이 아예 동작하지 않는다. 다른 빈을 통해 호출해야 매 시도마다 새 트랜잭션이 열린다.
 *
 * 그래서 이 클래스에는 @Transactional을 절대 붙이면 안 된다.
 */
@Component
@RequiredArgsConstructor
public class OptimisticReservationExecutor {

    private static final int MAX_ATTEMPTS = 50;
    private static final long BASE_BACKOFF_MILLIS = 5L;

    private final ReservationService reservationService;

    /** 측정용 누적 재시도 횟수. 실험 결과를 수치로 보기 위한 것이다. */
    private final AtomicLong retryCount = new AtomicLong();

    public ReservationResponse reserveWithRetry(String email, ReservationCreateRequest request) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return reservationService.reserveOptimistic(email, request);

            } catch (RuntimeException e) {
                if (!isOptimisticConflict(e)) {
                    throw e;   // 좌석 부족 같은 정상적인 실패는 재시도 대상이 아니다
                }
                retryCount.incrementAndGet();

                if (attempt == MAX_ATTEMPTS) {
                    throw new ReservationConflictException(MAX_ATTEMPTS);
                }
                backOff(attempt);
            }
        }
        throw new ReservationConflictException(MAX_ATTEMPTS);
    }

    /**
     * 낙관적 락 충돌은 계층마다 다른 타입으로 올라온다.
     *   - 스프링         : OptimisticLockingFailureException
     *   - JPA 표준       : jakarta.persistence.OptimisticLockException
     *   - 하이버네이트    : StaleObjectStateException
     *
     * 리포지토리를 거치면 스프링이 자기 타입으로 변환해 주지만,
     * EntityManager.flush()를 직접 호출하면 변환 계층을 타지 않아 원본 예외가 그대로 올라온다.
     * 그래서 세 가지를 모두 인식하고, 원인 체인까지 따라가며 확인한다.
     */
    private boolean isOptimisticConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof OptimisticLockingFailureException
                    || t instanceof OptimisticLockException
                    || t instanceof StaleObjectStateException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /**
     * 즉시 재시도하면 같은 상대와 또 부딪히기 쉬우므로 조금씩 늘려 가며 기다린다.
     * 무작위 값을 섞는 이유는, 충돌한 요청들이 같은 시점에 다시 몰려드는 것을 흩어놓기 위해서다.
     */
    private void backOff(int attempt) {
        long millis = BASE_BACKOFF_MILLIS * attempt;
        long jitter = (long) (Math.random() * BASE_BACKOFF_MILLIS);
        try {
            Thread.sleep(millis + jitter);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ReservationConflictException(attempt);
        }
    }

    public long getAndResetRetryCount() {
        return retryCount.getAndSet(0);
    }
}

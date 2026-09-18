package com.ticketing.reservation.service;

import com.ticketing.global.lock.LockAcquisitionException;
import com.ticketing.global.lock.RedisLockManager;
import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis 분산 락으로 보호하는 예매 실행기.
 *
 * 가장 중요한 규칙: 락의 범위가 트랜잭션보다 넓어야 한다.
 *
 *   [올바름]  락 획득 → 트랜잭션 시작 → 좌석 차감 → 커밋 → 락 해제
 *   [틀림]    트랜잭션 시작 → 락 획득 → 좌석 차감 → 락 해제 → 커밋
 *
 * 틀린 쪽은 락을 푼 뒤 커밋 전까지 아주 짧은 틈이 생긴다. 그 틈에 다음 요청이 락을 잡고
 * 아직 커밋되지 않은 옛 좌석 수를 읽어 버리면, 락을 걸었는데도 초과 예매가 난다.
 *
 * 그래서 이 클래스에는 @Transactional을 붙이면 안 된다. 트랜잭션은 안쪽의
 * reservationService 호출에서 시작되고 그 메서드가 반환될 때 커밋된다.
 * 락 해제는 그 뒤인 finally에서 이뤄진다.
 */
@Component
@RequiredArgsConstructor
public class RedisLockReservationExecutor {

    private static final String LOCK_KEY_PREFIX = "lock:schedule:";

    /** 락을 기다릴 최대 시간. 이 안에 못 잡으면 포기하고 사용자에게 재시도를 안내한다. */
    private static final Duration WAIT_TIME = Duration.ofSeconds(10);

    /** 락 보유 시간. 서버가 죽어도 이 시간이 지나면 자동 해제된다. */
    private static final Duration LEASE_TIME = Duration.ofSeconds(3);

    private final RedisLockManager redisLockManager;
    private final ReservationService reservationService;

    public ReservationResponse reserve(String email, ReservationCreateRequest request) {
        String key = LOCK_KEY_PREFIX + request.scheduleId();

        String token = redisLockManager.tryLock(key, WAIT_TIME, LEASE_TIME);
        if (token == null) {
            throw new LockAcquisitionException("예매 요청이 몰려 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        }

        try {
            // 이 호출이 끝나는 시점에 트랜잭션이 커밋된다.
            // 분산 락이 이미 동시 진입을 막고 있으므로 DB 락은 걸지 않는다.
            // (@Version은 그대로 남아 있어, 락이 예기치 않게 풀렸을 때의 안전망 역할을 한다)
            return reservationService.reserveOptimistic(email, request);
        } finally {
            redisLockManager.unlock(key, token);
        }
    }
}

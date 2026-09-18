package com.ticketing.reservation.service;

import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 요청이 고른 동시성 제어 방식으로 예매를 위임한다.
 *
 * 세 방식은 트랜잭션 경계가 서로 다르다. 비관적 락은 서비스 메서드가 곧 트랜잭션이지만,
 * 낙관적 락과 분산 락은 트랜잭션 "바깥"에서 재시도하거나 락을 잡아야 해서 실행기가 따로 있다.
 * 컨트롤러가 그 차이를 알 필요는 없으므로 이 파사드가 흡수한다.
 */
@Component
@RequiredArgsConstructor
public class ReservationFacade {

    private final ReservationService reservationService;
    private final OptimisticReservationExecutor optimisticReservationExecutor;
    private final RedisLockReservationExecutor redisLockReservationExecutor;

    public ReservationResponse reserve(String email, ReservationCreateRequest request, LockStrategy strategy) {
        return switch (strategy) {
            case PESSIMISTIC -> reservationService.reserve(email, request);
            case OPTIMISTIC -> optimisticReservationExecutor.reserveWithRetry(email, request);
            case REDIS -> redisLockReservationExecutor.reserve(email, request);
        };
    }
}

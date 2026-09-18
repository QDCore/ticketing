package com.ticketing.reservation.service;

/**
 * 좌석 차감을 보호하는 방식.
 *
 * 세 방식 모두 정합성은 보장한다. 성능 특성이 다를 뿐이다.
 * 비교 측정을 위해 요청마다 고를 수 있게 열어 두었고, 지정하지 않으면 PESSIMISTIC이 쓰인다.
 */
public enum LockStrategy {

    /** SELECT ... FOR UPDATE 로 행을 잠근다. 경합이 한 행에 몰릴 때 가장 빠르다. */
    PESSIMISTIC,

    /** @Version 으로 커밋 시점에 충돌을 감지하고 재시도한다. 충돌이 드물 때 유리하다. */
    OPTIMISTIC,

    /** Redis SET NX 로 애플리케이션 밖에서 조율한다. DB 커넥션을 점유하지 않는다. */
    REDIS
}

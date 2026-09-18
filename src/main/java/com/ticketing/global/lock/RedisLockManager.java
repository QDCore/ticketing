package com.ticketing.global.lock;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Redis 기반 분산 락.
 *
 * 핵심은 SET key value NX PX ttl 한 줄이다. "키가 없을 때만 쓴다(NX)"는 원자적 연산이라
 * 요청이 동시에 몰려도 정확히 하나만 성공한다.
 *
 * 직접 구현하면서 반드시 지켜야 하는 두 가지가 있다.
 *
 * 1) TTL(만료 시간)은 필수다
 *    락을 잡은 서버가 죽으면 아무도 그 키를 지워 주지 않는다. TTL이 없으면 그 회차는
 *    영원히 예매 불가가 된다. TTL이 있으면 시간이 지나 자동으로 풀린다.
 *
 * 2) 해제할 때 "내 락인지" 확인해야 한다
 *    A가 락을 잡았는데 처리가 길어져 TTL이 먼저 만료되고, 그 틈에 B가 락을 잡았다고 하자.
 *    이때 A가 뒤늦게 DEL을 호출하면 B의 락을 지워 버린다. 그래서 값에 소유자 토큰을 넣고
 *    "값이 내 토큰일 때만 삭제"해야 한다. 이 확인과 삭제는 반드시 원자적이어야 하므로
 *    Lua 스크립트로 한 번에 실행한다. GET 후 DEL을 따로 호출하면 그 사이에 또 만료될 수 있다.
 */
@Component
@RequiredArgsConstructor
public class RedisLockManager {

    /** 값이 내 토큰과 같을 때만 삭제한다. Redis는 스크립트를 단일 스레드로 원자 실행한다. */
    private static final RedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            else
                return 0
            end
            """, Long.class);

    private static final long BASE_BACKOFF_MILLIS = 3L;

    private final StringRedisTemplate redisTemplate;

    /**
     * 락을 잡을 때까지 기다린다.
     *
     * @return 획득에 성공하면 소유자 토큰, 제한 시간 안에 못 잡으면 null
     */
    public String tryLock(String key, Duration waitTime, Duration leaseTime) {
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + waitTime.toNanos();

        while (true) {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, token, leaseTime);
            if (Boolean.TRUE.equals(acquired)) {
                return token;
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            sleepBriefly();
        }
    }

    /**
     * 락을 해제한다. 이미 만료되었거나 남의 락이면 아무 일도 하지 않는다.
     */
    public void unlock(String key, String token) {
        redisTemplate.execute(UNLOCK_SCRIPT, List.of(key), token);
    }

    /**
     * 쉬지 않고 재시도하면 Redis에 불필요한 부하만 준다.
     * 무작위 값을 섞어 대기 중인 요청들이 같은 순간에 몰려드는 것을 흩어놓는다.
     */
    private void sleepBriefly() {
        try {
            Thread.sleep(BASE_BACKOFF_MILLIS + ThreadLocalRandom.current().nextLong(BASE_BACKOFF_MILLIS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LockAcquisitionException("락 대기 중 인터럽트되었습니다.");
        }
    }
}

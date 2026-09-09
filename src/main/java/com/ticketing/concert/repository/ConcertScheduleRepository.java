package com.ticketing.concert.repository;

import com.ticketing.concert.entity.ConcertSchedule;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ConcertScheduleRepository extends JpaRepository<ConcertSchedule, Long> {

    List<ConcertSchedule> findByConcertIdOrderByStartAtAsc(Long concertId);

    /**
     * 비관적 쓰기 락으로 회차를 조회한다. (SELECT ... FOR UPDATE)
     *
     * 조회하는 순간 해당 행에 X(배타) 락을 잡으므로, 같은 회차를 예매하려는 다른 트랜잭션은
     * 이 트랜잭션이 커밋될 때까지 대기한다. "조회 → 검사 → 차감"이 통째로 직렬화되어
     * Lost Update가 발생할 수 없다.
     *
     * 데드락도 사라진다. 락 없이 돌렸을 때는 reservation INSERT가 FK 확인을 위해 부모 행에
     * S락을 먼저 잡고 뒤이어 UPDATE가 X락을 요구해서, 모든 트랜잭션이 S를 쥔 채 X를 기다리며
     * 교착에 빠졌다. 처음부터 X락을 잡으면 락 획득 순서가 하나로 통일되므로 순환 대기가 생기지 않는다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ConcertSchedule s where s.id = :id")
    Optional<ConcertSchedule> findByIdForUpdate(@Param("id") Long id);
}

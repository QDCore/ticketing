package com.ticketing.concert.repository;

import com.ticketing.concert.entity.ConcertSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ConcertScheduleRepository extends JpaRepository<ConcertSchedule, Long> {

    List<ConcertSchedule> findByConcertIdOrderByStartAtAsc(Long concertId);
}

package com.ticketing.reservation.repository;

import com.ticketing.reservation.entity.Reservation;
import com.ticketing.reservation.entity.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    List<Reservation> findByMemberEmailOrderByIdDesc(String email);

    /** 4단계 동시성 테스트에서 "실제로 몇 장이 팔렸는지" 세는 데 쓴다. */
    long countByScheduleIdAndStatus(Long scheduleId, ReservationStatus status);
}

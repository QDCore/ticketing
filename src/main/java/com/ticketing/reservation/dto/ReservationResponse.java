package com.ticketing.reservation.dto;

import com.ticketing.reservation.entity.Reservation;
import com.ticketing.reservation.entity.ReservationStatus;

import java.time.LocalDateTime;

public record ReservationResponse(
        Long id,
        Long scheduleId,
        String concertTitle,
        LocalDateTime startAt,
        String memberNickname,
        int count,
        int totalPrice,
        ReservationStatus status,
        LocalDateTime createdAt
) {
    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getSchedule().getId(),
                reservation.getSchedule().getConcert().getTitle(),
                reservation.getSchedule().getStartAt(),
                reservation.getMember().getNickname(),
                reservation.getCount(),
                reservation.getTotalPrice(),
                reservation.getStatus(),
                reservation.getCreatedAt()
        );
    }
}

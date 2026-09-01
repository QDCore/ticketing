package com.ticketing.concert.dto;

import com.ticketing.concert.entity.ConcertSchedule;

import java.time.LocalDateTime;

public record ScheduleResponse(
        Long id,
        Long concertId,
        String concertTitle,
        LocalDateTime startAt,
        int totalSeats,
        int remainingSeats,
        int price
) {
    public static ScheduleResponse from(ConcertSchedule schedule) {
        return new ScheduleResponse(
                schedule.getId(),
                schedule.getConcert().getId(),
                schedule.getConcert().getTitle(),
                schedule.getStartAt(),
                schedule.getTotalSeats(),
                schedule.getRemainingSeats(),
                schedule.getPrice()
        );
    }
}

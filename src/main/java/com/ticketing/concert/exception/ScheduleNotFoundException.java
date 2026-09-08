package com.ticketing.concert.exception;

public class ScheduleNotFoundException extends RuntimeException {

    public ScheduleNotFoundException(Long id) {
        super("공연 회차를 찾을 수 없습니다. id=" + id);
    }
}

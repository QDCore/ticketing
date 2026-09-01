package com.ticketing.concert.exception;

public class ConcertNotFoundException extends RuntimeException {

    public ConcertNotFoundException(Long id) {
        super("공연을 찾을 수 없습니다. id=" + id);
    }
}

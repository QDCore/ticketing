package com.ticketing.reservation.exception;

public class AlreadyCanceledException extends RuntimeException {

    public AlreadyCanceledException(Long id) {
        super("이미 취소된 예매입니다. id=" + id);
    }
}

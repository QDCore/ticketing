package com.ticketing.reservation.exception;

public class ReservationConflictException extends RuntimeException {

    public ReservationConflictException(int attempts) {
        super("예매 요청이 몰려 처리하지 못했습니다. 잠시 후 다시 시도해 주세요. (시도 " + attempts + "회)");
    }
}

package com.ticketing.reservation.exception;

public class ReservationNotFoundException extends RuntimeException {

    public ReservationNotFoundException(Long id) {
        super("예매 내역을 찾을 수 없습니다. id=" + id);
    }
}

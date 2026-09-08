package com.ticketing.concert.exception;

public class NotEnoughSeatsException extends RuntimeException {

    public NotEnoughSeatsException(int remainingSeats, int requestedCount) {
        super("잔여 좌석이 부족합니다. 남은 좌석=" + remainingSeats + ", 요청 매수=" + requestedCount);
    }
}

package com.ticketing.concert.entity;

import com.ticketing.concert.exception.NotEnoughSeatsException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConcertSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "concert_id", nullable = false)
    private Concert concert;

    @Column(nullable = false)
    private LocalDateTime startAt;

    @Column(nullable = false)
    private int totalSeats;

    @Column(nullable = false)
    private int remainingSeats;

    @Column(nullable = false)
    private int price;

    public ConcertSchedule(Concert concert, LocalDateTime startAt, int totalSeats, int price) {
        this.concert = concert;
        this.startAt = startAt;
        this.totalSeats = totalSeats;
        this.remainingSeats = totalSeats;
        this.price = price;
    }

    /**
     * 좌석을 차감한다.
     * 아직 동시성 제어가 없는 버전이다. 여러 요청이 동시에 들어오면
     * 잔여 좌석보다 많이 팔리는 문제가 발생한다. (4단계에서 재현, 5단계에서 해결)
     */
    public void decreaseSeats(int count) {
        if (this.remainingSeats < count) {
            throw new NotEnoughSeatsException(this.remainingSeats, count);
        }
        this.remainingSeats -= count;
    }

    public void increaseSeats(int count) {
        this.remainingSeats += count;
    }
}

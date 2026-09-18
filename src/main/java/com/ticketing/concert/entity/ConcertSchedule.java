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
import jakarta.persistence.Version;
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

    /**
     * 낙관적 락용 버전 컬럼.
     *
     * 이 필드가 있으면 JPA는 UPDATE에 자동으로 조건을 붙인다.
     *   UPDATE concert_schedule SET ..., version = 4 WHERE id = ? AND version = 3
     * 다른 트랜잭션이 먼저 커밋해 version이 올라가 있으면 0행이 수정되고,
     * JPA가 이를 감지해 ObjectOptimisticLockingFailureException을 던진다.
     *
     * 비관적 락(findByIdForUpdate) 경로에는 영향이 없다. 이미 행이 잠겨 직렬화되므로
     * 버전이 어긋날 일 자체가 없기 때문이다.
     */
    @Version
    private Long version;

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

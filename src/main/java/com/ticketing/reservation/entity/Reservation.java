package com.ticketing.reservation.entity;

import com.ticketing.concert.entity.ConcertSchedule;
import com.ticketing.member.entity.Member;
import com.ticketing.reservation.exception.AlreadyCanceledException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "schedule_id", nullable = false)
    private ConcertSchedule schedule;

    @Column(nullable = false)
    private int count;

    /** 예매 시점의 가격 × 매수. 나중에 공연 가격이 바뀌어도 결제 금액은 그대로 남는다. */
    @Column(nullable = false)
    private int totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    public Reservation(Member member, ConcertSchedule schedule, int count) {
        this.member = member;
        this.schedule = schedule;
        this.count = count;
        this.totalPrice = schedule.getPrice() * count;
        this.status = ReservationStatus.RESERVED;
        this.createdAt = LocalDateTime.now();
    }

    public void cancel() {
        if (this.status == ReservationStatus.CANCELED) {
            throw new AlreadyCanceledException(this.id);
        }
        this.status = ReservationStatus.CANCELED;
    }

    public boolean isOwnedBy(String email) {
        return this.member.getEmail().equals(email);
    }
}

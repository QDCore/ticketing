package com.ticketing.reservation.service;

import com.ticketing.concert.entity.ConcertSchedule;
import com.ticketing.concert.service.ConcertService;
import com.ticketing.global.exception.ForbiddenException;
import com.ticketing.member.entity.Member;
import com.ticketing.member.service.MemberService;
import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
import com.ticketing.reservation.entity.Reservation;
import com.ticketing.reservation.exception.ReservationNotFoundException;
import com.ticketing.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReservationService {

    private final ReservationRepository reservationRepository;
    private final ConcertService concertService;
    private final MemberService memberService;

    /**
     * 예매한다.
     *
     * ⚠️ 주의: 이 메서드에는 의도적으로 동시성 제어가 없다.
     *
     * 아래 세 줄은 "조회 → 검사 → 차감"이라는 전형적인 Read-Modify-Write 구조다.
     * 요청이 하나씩 들어오면 아무 문제가 없지만, 여러 요청이 동시에 들어오면
     * 모두가 차감 전의 remainingSeats를 읽고 각자 "자리가 있다"고 판단해 버린다.
     * 그 결과 잔여 좌석보다 많은 예매가 성사된다. (= Race Condition)
     *
     * 4단계에서 이 문제를 테스트로 재현하고, 5~7단계에서 락으로 해결한다.
     * 그때까지 이 코드는 "고치지 않은 채로" 둔다.
     */
    @Transactional
    public ReservationResponse reserve(String email, ReservationCreateRequest request) {
        Member member = memberService.getByEmail(email);
        ConcertSchedule schedule = concertService.getScheduleEntity(request.scheduleId());

        schedule.decreaseSeats(request.count());   // ← 여기가 문제의 지점

        Reservation reservation = new Reservation(member, schedule, request.count());
        return ReservationResponse.from(reservationRepository.save(reservation));
    }

    public List<ReservationResponse> getMyReservations(String email) {
        return reservationRepository.findByMemberEmailOrderByIdDesc(email).stream()
                .map(ReservationResponse::from)
                .toList();
    }

    public ReservationResponse getReservation(String email, Long reservationId) {
        return ReservationResponse.from(getOwnedReservation(email, reservationId));
    }

    @Transactional
    public ReservationResponse cancel(String email, Long reservationId) {
        Reservation reservation = getOwnedReservation(email, reservationId);

        reservation.cancel();
        reservation.getSchedule().increaseSeats(reservation.getCount());   // 좌석 복구

        return ReservationResponse.from(reservation);
    }

    private Reservation getOwnedReservation(String email, Long reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));

        if (!reservation.isOwnedBy(email)) {
            throw new ForbiddenException("본인의 예매만 조회·취소할 수 있습니다.");
        }
        return reservation;
    }
}

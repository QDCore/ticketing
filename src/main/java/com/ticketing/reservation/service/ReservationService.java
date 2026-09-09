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
     * 예매한다. 좌석 차감은 비관적 쓰기 락으로 보호한다.
     *
     * "조회 → 검사 → 차감"은 Read-Modify-Write 구조라 그냥 두면 동시 요청에서 깨진다.
     * 락 없이 10석에 100명을 동시에 붙였을 때 실제로 측정된 결과는 다음과 같았다.
     *   - 성공 8 / 실패 92 (실패 전부 MySQL Deadlock)
     *   - 잔여 좌석 3, 발행 티켓 8  ->  8 + 3 = 11 (차감 1건 유실, Lost Update)
     *
     * getScheduleEntityForUpdate()가 SELECT ... FOR UPDATE로 행을 잠그면서
     * 이 세 동작이 트랜잭션 단위로 직렬화된다.
     */
    @Transactional
    public ReservationResponse reserve(String email, ReservationCreateRequest request) {
        Member member = memberService.getByEmail(email);
        ConcertSchedule schedule = concertService.getScheduleEntityForUpdate(request.scheduleId());

        schedule.decreaseSeats(request.count());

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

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
import jakarta.persistence.EntityManager;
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
    private final EntityManager entityManager;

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

    /**
     * 낙관적 락 방식의 예매. 비교 실험을 위해 비관적 락 경로와 나란히 둔다.
     *
     * 행을 잠그지 않고 그냥 읽는다. 대신 ConcertSchedule의 @Version 덕분에
     * 커밋 시점의 UPDATE에 "WHERE version = 내가 읽은 값" 조건이 붙는다.
     * 그사이 누가 먼저 커밋했다면 0행이 수정되고 ObjectOptimisticLockingFailureException이 터진다.
     *
     * 주의: 재시도는 이 메서드 안에서 하면 안 된다. 예외가 나면 트랜잭션이 이미 롤백 대상이라
     * 같은 트랜잭션 안에서 다시 시도해봐야 소용없다. 재시도는 트랜잭션 "바깥"인
     * OptimisticReservationExecutor가 담당한다.
     */
    @Transactional
    public ReservationResponse reserveOptimistic(String email, ReservationCreateRequest request) {
        Member member = memberService.getByEmail(email);
        ConcertSchedule schedule = concertService.getScheduleEntity(request.scheduleId());

        schedule.decreaseSeats(request.count());

        // 여기서 flush를 하지 않으면 데드락이 난다.
        //
        // JPA는 커밋 시점에 INSERT를 UPDATE보다 먼저 내보낸다. 그러면
        //   1) reservation INSERT가 FK 확인을 위해 concert_schedule 부모 행에 S락을 잡고
        //   2) 뒤이은 concert_schedule UPDATE가 같은 행의 X락을 요구한다
        // 모든 트랜잭션이 S를 쥔 채 X를 기다려 순환 대기에 빠진다.
        // (@Version은 Lost Update를 막을 뿐, 락을 잡는 순서를 바꿔 주지는 않는다)
        //
        // 좌석 UPDATE를 먼저 내보내 X락부터 잡게 하면 락 획득 순서가 통일되어 데드락이 사라진다.
        entityManager.flush();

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

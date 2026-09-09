package com.ticketing.concert.service;

import com.ticketing.concert.dto.ConcertCreateRequest;
import com.ticketing.concert.dto.ConcertResponse;
import com.ticketing.concert.dto.ScheduleCreateRequest;
import com.ticketing.concert.dto.ScheduleResponse;
import com.ticketing.concert.entity.Concert;
import com.ticketing.concert.entity.ConcertSchedule;
import com.ticketing.concert.exception.ConcertNotFoundException;
import com.ticketing.concert.exception.ScheduleNotFoundException;
import com.ticketing.concert.repository.ConcertRepository;
import com.ticketing.concert.repository.ConcertScheduleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConcertService {

    private final ConcertRepository concertRepository;
    private final ConcertScheduleRepository concertScheduleRepository;

    @Transactional
    public ConcertResponse createConcert(ConcertCreateRequest request) {
        Concert concert = new Concert(
                request.title(),
                request.artist(),
                request.venue(),
                request.description()
        );
        return ConcertResponse.from(concertRepository.save(concert));
    }

    public List<ConcertResponse> getConcerts() {
        return concertRepository.findAll().stream()
                .map(ConcertResponse::from)
                .toList();
    }

    public ConcertResponse getConcert(Long id) {
        return ConcertResponse.from(getConcertEntity(id));
    }

    @Transactional
    public ScheduleResponse addSchedule(Long concertId, ScheduleCreateRequest request) {
        Concert concert = getConcertEntity(concertId);

        ConcertSchedule schedule = new ConcertSchedule(
                concert,
                request.startAt(),
                request.totalSeats(),
                request.price()
        );
        return ScheduleResponse.from(concertScheduleRepository.save(schedule));
    }

    public List<ScheduleResponse> getSchedules(Long concertId) {
        getConcertEntity(concertId);

        return concertScheduleRepository.findByConcertIdOrderByStartAtAsc(concertId).stream()
                .map(ScheduleResponse::from)
                .toList();
    }

    /**
     * 다른 서비스에서도 재사용할 수 있도록 엔티티 조회를 한 곳으로 모은다.
     */
    public Concert getConcertEntity(Long id) {
        return concertRepository.findById(id)
                .orElseThrow(() -> new ConcertNotFoundException(id));
    }

    /**
     * 단순 조회용. 좌석을 변경하지 않는 경우에만 쓴다.
     */
    public ConcertSchedule getScheduleEntity(Long scheduleId) {
        return concertScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new ScheduleNotFoundException(scheduleId));
    }

    /**
     * 좌석을 차감할 때 쓰는 조회. 비관적 쓰기 락을 잡는다.
     * 반드시 트랜잭션 안에서 호출해야 락이 커밋 시점까지 유지된다.
     */
    public ConcertSchedule getScheduleEntityForUpdate(Long scheduleId) {
        return concertScheduleRepository.findByIdForUpdate(scheduleId)
                .orElseThrow(() -> new ScheduleNotFoundException(scheduleId));
    }
}

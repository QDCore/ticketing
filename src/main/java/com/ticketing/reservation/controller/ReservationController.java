package com.ticketing.reservation.controller;

import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
import com.ticketing.reservation.service.LockStrategy;
import com.ticketing.reservation.service.ReservationFacade;
import com.ticketing.reservation.service.ReservationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reservations")
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;
    private final ReservationFacade reservationFacade;

    /**
     * 예매한다.
     *
     * lockStrategy는 동시성 제어 방식을 고르는 파라미터로, 세 방식의 성능을 같은 조건에서
     * 비교하기 위해 열어 두었다. 생략하면 기본값인 PESSIMISTIC이 쓰인다.
     * 어느 값을 주든 정합성은 동일하게 보장된다.
     */
    @PostMapping
    public ResponseEntity<ReservationResponse> reserve(
            @AuthenticationPrincipal String email,
            @Valid @RequestBody ReservationCreateRequest request,
            @RequestParam(defaultValue = "PESSIMISTIC") LockStrategy lockStrategy) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(reservationFacade.reserve(email, request, lockStrategy));
    }

    @GetMapping("/me")
    public ResponseEntity<List<ReservationResponse>> getMyReservations(
            @AuthenticationPrincipal String email) {

        return ResponseEntity.ok(reservationService.getMyReservations(email));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ReservationResponse> getReservation(
            @AuthenticationPrincipal String email,
            @PathVariable Long id) {

        return ResponseEntity.ok(reservationService.getReservation(email, id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ReservationResponse> cancel(
            @AuthenticationPrincipal String email,
            @PathVariable Long id) {

        return ResponseEntity.ok(reservationService.cancel(email, id));
    }
}

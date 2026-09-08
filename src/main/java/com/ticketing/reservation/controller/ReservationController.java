package com.ticketing.reservation.controller;

import com.ticketing.reservation.dto.ReservationCreateRequest;
import com.ticketing.reservation.dto.ReservationResponse;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reservations")
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping
    public ResponseEntity<ReservationResponse> reserve(
            @AuthenticationPrincipal String email,
            @Valid @RequestBody ReservationCreateRequest request) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(reservationService.reserve(email, request));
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

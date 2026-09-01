package com.ticketing.concert.controller;

import com.ticketing.concert.dto.ConcertCreateRequest;
import com.ticketing.concert.dto.ConcertResponse;
import com.ticketing.concert.dto.ScheduleCreateRequest;
import com.ticketing.concert.dto.ScheduleResponse;
import com.ticketing.concert.service.ConcertService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/concerts")
@RequiredArgsConstructor
public class ConcertController {

    private final ConcertService concertService;

    @PostMapping
    public ResponseEntity<ConcertResponse> createConcert(@Valid @RequestBody ConcertCreateRequest request) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(concertService.createConcert(request));
    }

    @GetMapping
    public ResponseEntity<List<ConcertResponse>> getConcerts() {
        return ResponseEntity.ok(concertService.getConcerts());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ConcertResponse> getConcert(@PathVariable Long id) {
        return ResponseEntity.ok(concertService.getConcert(id));
    }

    @PostMapping("/{id}/schedules")
    public ResponseEntity<ScheduleResponse> addSchedule(
            @PathVariable Long id,
            @Valid @RequestBody ScheduleCreateRequest request) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(concertService.addSchedule(id, request));
    }

    @GetMapping("/{id}/schedules")
    public ResponseEntity<List<ScheduleResponse>> getSchedules(@PathVariable Long id) {
        return ResponseEntity.ok(concertService.getSchedules(id));
    }
}

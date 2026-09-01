package com.ticketing.concert.dto;

import com.ticketing.concert.entity.Concert;

import java.time.LocalDateTime;

public record ConcertResponse(
        Long id,
        String title,
        String artist,
        String venue,
        String description,
        LocalDateTime createdAt
) {
    public static ConcertResponse from(Concert concert) {
        return new ConcertResponse(
                concert.getId(),
                concert.getTitle(),
                concert.getArtist(),
                concert.getVenue(),
                concert.getDescription(),
                concert.getCreatedAt()
        );
    }
}

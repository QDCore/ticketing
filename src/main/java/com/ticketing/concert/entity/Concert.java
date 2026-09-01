package com.ticketing.concert.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Concert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(nullable = false, length = 50)
    private String artist;

    @Column(nullable = false, length = 100)
    private String venue;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    public Concert(String title, String artist, String venue, String description) {
        this.title = title;
        this.artist = artist;
        this.venue = venue;
        this.description = description;
        this.createdAt = LocalDateTime.now();
    }

    public void update(String title, String artist, String venue, String description) {
        this.title = title;
        this.artist = artist;
        this.venue = venue;
        this.description = description;
    }
}

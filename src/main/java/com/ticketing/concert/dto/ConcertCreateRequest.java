package com.ticketing.concert.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConcertCreateRequest(

        @NotBlank(message = "공연 제목은 필수입니다.")
        @Size(max = 100, message = "공연 제목은 100자를 넘을 수 없습니다.")
        String title,

        @NotBlank(message = "아티스트는 필수입니다.")
        @Size(max = 50, message = "아티스트는 50자를 넘을 수 없습니다.")
        String artist,

        @NotBlank(message = "공연장은 필수입니다.")
        @Size(max = 100, message = "공연장은 100자를 넘을 수 없습니다.")
        String venue,

        String description
) {
}

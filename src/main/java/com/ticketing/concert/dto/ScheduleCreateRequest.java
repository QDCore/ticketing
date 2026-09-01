package com.ticketing.concert.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record ScheduleCreateRequest(

        @NotNull(message = "공연 시작 일시는 필수입니다.")
        @Future(message = "공연 시작 일시는 미래여야 합니다.")
        LocalDateTime startAt,

        @NotNull(message = "총 좌석 수는 필수입니다.")
        @Min(value = 1, message = "총 좌석 수는 1석 이상이어야 합니다.")
        Integer totalSeats,

        @NotNull(message = "가격은 필수입니다.")
        @Min(value = 0, message = "가격은 0원 이상이어야 합니다.")
        Integer price
) {
}

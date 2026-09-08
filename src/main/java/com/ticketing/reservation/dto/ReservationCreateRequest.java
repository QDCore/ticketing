package com.ticketing.reservation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ReservationCreateRequest(

        @NotNull(message = "공연 회차 id는 필수입니다.")
        Long scheduleId,

        @NotNull(message = "예매 매수는 필수입니다.")
        @Min(value = 1, message = "1매 이상 예매해야 합니다.")
        @Max(value = 4, message = "1인당 최대 4매까지 예매할 수 있습니다.")
        Integer count
) {
}

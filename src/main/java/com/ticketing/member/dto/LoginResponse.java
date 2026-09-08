package com.ticketing.member.dto;

public record LoginResponse(
        String accessToken,
        String nickname
) {
}

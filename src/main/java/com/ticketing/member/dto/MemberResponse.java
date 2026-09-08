package com.ticketing.member.dto;

import com.ticketing.member.entity.Member;

import java.time.LocalDateTime;

/**
 * 비밀번호는 해시라도 절대 응답에 포함하지 않는다.
 */
public record MemberResponse(
        Long id,
        String email,
        String nickname,
        LocalDateTime createdAt
) {
    public static MemberResponse from(Member member) {
        return new MemberResponse(
                member.getId(),
                member.getEmail(),
                member.getNickname(),
                member.getCreatedAt()
        );
    }
}

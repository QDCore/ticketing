package com.ticketing.member.controller;

import com.ticketing.member.dto.LoginRequest;
import com.ticketing.member.dto.LoginResponse;
import com.ticketing.member.dto.MemberResponse;
import com.ticketing.member.dto.SignupRequest;
import com.ticketing.member.service.MemberService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;

    @PostMapping("/signup")
    public ResponseEntity<MemberResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(memberService.signup(request));
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(memberService.login(request));
    }

    /**
     * 토큰이 실제로 "누구인지"를 실어 나르는지 확인하는 엔드포인트.
     * @AuthenticationPrincipal 이 필터에서 심어둔 이메일을 꺼내 준다.
     */
    @GetMapping("/me")
    public ResponseEntity<MemberResponse> me(@AuthenticationPrincipal String email) {
        return ResponseEntity.ok(MemberResponse.from(memberService.getByEmail(email)));
    }
}

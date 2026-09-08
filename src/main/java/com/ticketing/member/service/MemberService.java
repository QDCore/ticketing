package com.ticketing.member.service;

import com.ticketing.global.jwt.JwtProvider;
import com.ticketing.member.dto.LoginRequest;
import com.ticketing.member.dto.LoginResponse;
import com.ticketing.member.dto.MemberResponse;
import com.ticketing.member.dto.SignupRequest;
import com.ticketing.member.entity.Member;
import com.ticketing.member.exception.DuplicateEmailException;
import com.ticketing.member.exception.InvalidCredentialsException;
import com.ticketing.member.exception.MemberNotFoundException;
import com.ticketing.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;

    @Transactional
    public MemberResponse signup(SignupRequest request) {
        if (memberRepository.existsByEmail(request.email())) {
            throw new DuplicateEmailException(request.email());
        }

        Member member = new Member(
                request.email(),
                passwordEncoder.encode(request.password()),   // 원문이 아니라 해시를 저장
                request.nickname()
        );
        return MemberResponse.from(memberRepository.save(member));
    }

    public LoginResponse login(LoginRequest request) {
        Member member = memberRepository.findByEmail(request.email())
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.password(), member.getPassword())) {
            throw new InvalidCredentialsException();
        }

        String token = jwtProvider.createToken(member.getEmail());
        return new LoginResponse(token, member.getNickname());
    }

    /**
     * 다른 서비스(예매 등)에서 현재 로그인 사용자를 조회할 때 쓴다.
     */
    public Member getByEmail(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new MemberNotFoundException(email));
    }
}

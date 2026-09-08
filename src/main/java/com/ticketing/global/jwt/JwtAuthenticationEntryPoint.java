package com.ticketing.global.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.global.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 인증이 필요한데 인증되지 않은 요청이 왔을 때 401 JSON을 내려준다.
 * 기본 동작은 로그인 페이지로 리다이렉트라서, REST API에서는 반드시 갈아끼워야 한다.
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        ErrorResponse body = ErrorResponse.of(
                HttpStatus.UNAUTHORIZED.value(),
                "인증이 필요합니다. 로그인 후 발급받은 토큰을 Authorization 헤더에 담아 주세요."
        );

        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}

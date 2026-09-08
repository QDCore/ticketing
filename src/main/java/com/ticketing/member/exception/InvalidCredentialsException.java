package com.ticketing.member.exception;

/**
 * 이메일이 없든 비밀번호가 틀리든 같은 예외/메시지를 쓴다.
 * 구분해서 알려주면 "이 이메일은 가입되어 있다"는 정보가 새어 나간다.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("이메일 또는 비밀번호가 올바르지 않습니다.");
    }
}

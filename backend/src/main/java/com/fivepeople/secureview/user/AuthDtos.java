package com.fivepeople.secureview.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** 계정 API의 요청·응답 모양 (API 명세 "계정 API") */
public final class AuthDtos {

    private AuthDtos() {}

    public record SignupRequest(
            @NotBlank(message = "아이디를 입력해 주세요.")
            @Pattern(regexp = "^[a-z0-9]{4,20}$", message = "아이디는 영어 소문자·숫자 4~20자입니다.")
            String username,

            @NotBlank(message = "비밀번호를 입력해 주세요.")
            @Size(min = 8, max = 64, message = "비밀번호는 8~64자입니다.")
            String password,

            @NotBlank(message = "닉네임을 입력해 주세요.")
            @Size(min = 1, max = 20, message = "닉네임은 1~20자입니다.")
            String nickname) {}

    public record LoginRequest(
            @NotBlank(message = "아이디를 입력해 주세요.") String username,
            @NotBlank(message = "비밀번호를 입력해 주세요.") String password) {}

    public record UserResponse(UUID userId, String username, String nickname) {
        static UserResponse from(User u) {
            return new UserResponse(u.getId(), u.getUsername(), u.getNickname());
        }
        static UserResponse from(LoginUser u) {
            return new UserResponse(u.getId(), u.getUsername(), u.getNickname());
        }
    }
}

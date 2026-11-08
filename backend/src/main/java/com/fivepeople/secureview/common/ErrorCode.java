package com.fivepeople.secureview.common;

import org.springframework.http.HttpStatus;

/**
 * API 명세 "공통 규칙 > 에러 응답" 표와 1:1로 맞춘 에러 목록.
 * 화면은 error 값(이 enum 이름)으로 분기하고, message는 그대로 보여주면 된다.
 */
public enum ErrorCode {
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값을 확인해 주세요."),
    INVALID_FILE_TYPE(HttpStatus.BAD_REQUEST, ".java 파일만 올릴 수 있습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "요청이 거부되었습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "찾을 수 없습니다."),
    DUPLICATE_USERNAME(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
    JOB_ALREADY_RUNNING(HttpStatus.CONFLICT, "이미 진행 중인 분석이 있습니다. 끝난 뒤 다시 올려 주세요."),
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "파일은 1MB 이하만 가능합니다."),
    TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this.status = status;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() { return status; }
    public String defaultMessage() { return defaultMessage; }
}

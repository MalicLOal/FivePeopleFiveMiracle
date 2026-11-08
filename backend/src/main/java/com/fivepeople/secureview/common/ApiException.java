package com.fivepeople.secureview.common;

/**
 * 우리 코드에서 "이 에러 코드로 응답해라"라고 던지는 예외.
 * GlobalExceptionHandler가 받아서 명세의 에러 JSON으로 바꿔준다.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code) {
        this(code, code.defaultMessage());
    }

    public ApiException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() { return code; }
}

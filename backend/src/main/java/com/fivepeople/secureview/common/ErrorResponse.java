package com.fivepeople.secureview.common;

/** 모든 에러 응답의 모양: { "error": "...", "message": "..." } */
public record ErrorResponse(String error, String message) {

    public static ErrorResponse of(ErrorCode code, String message) {
        return new ErrorResponse(code.name(), message);
    }

    /** 보안 필터처럼 Spring MVC 바깥에서 JSON을 직접 써야 할 때 사용 */
    public String toJson() {
        return "{\"error\":\"" + escape(error) + "\",\"message\":\"" + escape(message) + "\"}";
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

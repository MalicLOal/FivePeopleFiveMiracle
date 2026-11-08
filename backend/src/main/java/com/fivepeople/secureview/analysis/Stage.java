package com.fivepeople.secureview.analysis;

/** 파이프라인 단계와 화면에 보여줄 이름 */
public enum Stage {
    S0("업로드 확인 중"),
    S1("빌드 중"),
    S2("정적 분석 중"),
    S3("결과 정리 중"),
    S4("함수 추출 중"),
    S5("LLM 판정 중"),
    S6("수정안 생성 중"),
    S7("재검증 중"),
    S8("리포트 작성 중");

    private final String label;

    Stage(String label) { this.label = label; }

    public String label() { return label; }
}

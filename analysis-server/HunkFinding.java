package com.example.review.staticanalysis.model;

/** 변경 hunk에 매칭된 정적 분석 결과. LLM 검토 후보 단위. */
public record HunkFinding(
        String path,
        Hunk hunk,
        int line,
        String ruleId,
        String category,
        int rank,
        String message) {
}

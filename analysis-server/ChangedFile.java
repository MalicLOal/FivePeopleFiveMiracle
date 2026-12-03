package com.example.review.staticanalysis.model;

import java.util.List;

public record ChangedFile(String path, ChangeType changeType, List<Hunk> hunks) {

    public enum ChangeType { ADDED, MODIFIED, RENAMED, DELETED }

    /* 분석 대상: 삭제되지 않았고, 새 파일 쪽 hunk가 있는 .java 파일 */
    public boolean isAnalyzableJava() {
        return path.endsWith(".java")
                && changeType != ChangeType.DELETED
                && hunks != null && !hunks.isEmpty();
    }
}

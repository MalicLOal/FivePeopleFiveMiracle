package com.fivepeople.secureview.analysis.dto;

import com.fivepeople.secureview.analysis.JobStatus;
import com.fivepeople.secureview.analysis.Severity;
import com.fivepeople.secureview.analysis.Stage;
import com.fivepeople.secureview.analysis.Verdict;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * 분석 API의 응답 모양 (API 명세 "분석 API" ①~⑤).
 * record = 값만 담는 간단한 클래스. Spring이 자동으로 JSON으로 바꿔준다.
 */
public final class AnalysisDtos {

    private AnalysisDtos() {}

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    /** 시각은 한국 시간대 ISO 8601로 (예: 2026-11-13T14:00:00+09:00) */
    public static OffsetDateTime kst(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.SECONDS).atZone(SEOUL).toOffsetDateTime();
    }

    /** ① 업로드 응답 */
    public record JobCreatedResponse(UUID jobId, JobStatus status, OffsetDateTime createdAt) {}

    /** ② 진행 상황 */
    public record StatusResponse(UUID jobId, JobStatus status, Stage stage, String stageLabel,
                                 int progress, double elapsedSec, String message) {}

    /** ③ 결과 요약 + 목록 */
    public record AnalysisResponse(UUID jobId, String fileName, JobStatus status, OffsetDateTime createdAt,
                                   double elapsedSec, Summary summary, List<FindingSummary> findings) {}

    public record Summary(long high, long medium, long low, long falsePositive, long undecided) {}

    public record FindingSummary(UUID findingId, String cwe, String title, Severity severity,
                                 int line, String functionName, Verdict verdict) {}

    /** ④ 경고 상세 */
    public record FindingDetailResponse(UUID findingId, String cwe, String title, Severity severity,
                                        String tool, String ruleId, String toolMessage, int line,
                                        FunctionInfo function, LlmInfo llm, LearnMore learnMore) {}

    public record FunctionInfo(String name, Integer startLine, Integer endLine, String code) {}

    public record LlmInfo(Verdict verdict, List<Integer> evidenceLines, String explanation,
                          String attackExample, String model) {}

    public record LearnMore(Integer cweId, String url) {}

    /** ⑤ 내 기록 */
    public record HistoryPage(List<HistoryItem> items, int page, int totalPages) {}

    public record HistoryItem(UUID jobId, String fileName, JobStatus status,
                              OffsetDateTime createdAt, long trueFindings) {}
}

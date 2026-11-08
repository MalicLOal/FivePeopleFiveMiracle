package com.fivepeople.secureview.analysis;

import com.fivepeople.secureview.analysis.dto.AnalysisDtos.AnalysisResponse;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.FindingDetailResponse;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.FindingSummary;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.FunctionInfo;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.HistoryItem;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.HistoryPage;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.LearnMore;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.LlmInfo;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.StatusResponse;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.Summary;
import com.fivepeople.secureview.common.ApiException;
import com.fivepeople.secureview.common.ErrorCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.fivepeople.secureview.analysis.dto.AnalysisDtos.kst;

/**
 * 분석 결과 조회 (②③④⑤). 민재님 담당.
 * 모든 메서드가 먼저 loadOwned()로 "주인이 나인지"를 확인한다.
 */
@Service
@Transactional(readOnly = true)
public class AnalysisQueryService {

    private final AnalysisRepository analysisRepository;
    private final FindingRepository findingRepository;

    public AnalysisQueryService(AnalysisRepository analysisRepository, FindingRepository findingRepository) {
        this.analysisRepository = analysisRepository;
        this.findingRepository = findingRepository;
    }

    /** ② 진행 상황 */
    public StatusResponse status(UUID jobId, UUID userId) {
        Analysis a = loadOwned(jobId, userId);
        String label = switch (a.getStatus()) {
            case DONE -> "완료";
            case FAILED -> "실패";
            case QUEUED -> "대기 중";
            case RUNNING -> a.getStage().label();
        };
        return new StatusResponse(a.getId(), a.getStatus(), a.getStage(), label,
                a.getProgress(), a.currentElapsedSec(), a.getMessage());
    }

    /** ③ 결과 요약 + 경고 목록 */
    public AnalysisResponse result(UUID jobId, UUID userId) {
        Analysis a = loadOwned(jobId, userId);
        List<Finding> findings = a.getStatus() == JobStatus.DONE ? findingRepository.findByAnalysisId(jobId) : List.of();

        Summary summary = new Summary(
                countTrue(findings, Severity.HIGH),
                countTrue(findings, Severity.MEDIUM),
                countTrue(findings, Severity.LOW),
                findings.stream().filter(f -> f.getVerdict() == Verdict.LIKELY_FALSE_POSITIVE).count(),
                findings.stream().filter(f -> f.getVerdict() == null || f.getVerdict() == Verdict.UNDECIDED).count());

        List<FindingSummary> items = findings.stream()
                .sorted(Comparator.comparing(Finding::getSeverity).thenComparingInt(Finding::getLine)) // 심각도 높은 순 → 라인 순
                .map(f -> new FindingSummary(f.getId(), f.getCwe(), f.getTitle(), f.getSeverity(),
                        f.getLine(), f.getFunctionName(), f.getVerdict()))
                .toList();

        return new AnalysisResponse(a.getId(), a.getFileName(), a.getStatus(), kst(a.getCreatedAt()),
                a.currentElapsedSec(), summary, items);
    }

    /** ④ 경고 상세 */
    public FindingDetailResponse finding(UUID jobId, UUID findingId, UUID userId) {
        loadOwned(jobId, userId); // 작업 주인 확인이 먼저
        Finding f = findingRepository.findByIdAndAnalysisId(findingId, jobId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        Integer cweId = f.getCweNumber();
        return new FindingDetailResponse(f.getId(), f.getCwe(), f.getTitle(), f.getSeverity(),
                f.getTool(), f.getRuleId(), f.getToolMessage(), f.getLine(),
                new FunctionInfo(f.getFunctionName(), f.getFunctionStartLine(), f.getFunctionEndLine(), f.getFunctionCode()),
                new LlmInfo(f.getVerdict(), f.getEvidenceLineList(), f.getExplanation(), f.getAttackExample(), f.getLlmModel()),
                new LearnMore(cweId, cweId == null ? null : "/learn/cwe/" + cweId));
    }

    /** ⑤ 내 기록 (최신순) */
    public HistoryPage history(UUID userId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 50);
        Page<Analysis> result = analysisRepository.findByUserIdOrderByCreatedAtDesc(
                userId, PageRequest.of(Math.max(page, 0), safeSize));
        List<HistoryItem> items = result.getContent().stream()
                .map(a -> new HistoryItem(a.getId(), a.getFileName(), a.getStatus(), kst(a.getCreatedAt()),
                        findingRepository.countByAnalysisIdAndVerdict(a.getId(), Verdict.TRUE_POSITIVE)))
                .toList();
        return new HistoryPage(items, result.getNumber(), result.getTotalPages());
    }

    /** 작업이 없거나 남의 것이면 둘 다 404 (존재 여부를 알려주지 않으려고 403 대신 404) */
    private Analysis loadOwned(UUID jobId, UUID userId) {
        return analysisRepository.findByIdAndUserId(jobId, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "분석 작업을 찾을 수 없습니다."));
    }

    private static long countTrue(List<Finding> findings, Severity severity) {
        return findings.stream()
                .filter(f -> f.getVerdict() == Verdict.TRUE_POSITIVE && f.getSeverity() == severity)
                .count();
    }
}

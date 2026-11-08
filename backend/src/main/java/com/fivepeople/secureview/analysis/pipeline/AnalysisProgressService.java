package com.fivepeople.secureview.analysis.pipeline;

import com.fivepeople.secureview.analysis.Analysis;
import com.fivepeople.secureview.analysis.AnalysisRepository;
import com.fivepeople.secureview.analysis.Finding;
import com.fivepeople.secureview.analysis.FindingRepository;
import com.fivepeople.secureview.analysis.Stage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * 파이프라인이 진행 상황과 결과를 DB에 쓰는 곳.
 * 화면은 ② 진행 상황 API로 이 값을 읽어 간다.
 * (진짜 파이프라인으로 바꿔도 이 클래스는 그대로 쓴다)
 */
@Service
@Transactional
public class AnalysisProgressService {

    private final AnalysisRepository analysisRepository;
    private final FindingRepository findingRepository;

    public AnalysisProgressService(AnalysisRepository analysisRepository, FindingRepository findingRepository) {
        this.analysisRepository = analysisRepository;
        this.findingRepository = findingRepository;
    }

    /** 단계별 진행률: S0 5, S1 15, S2 35, S3 45, S4 55, S5 55~95 (명세 ②) */
    public void moveTo(UUID jobId, Stage stage, int progress) {
        load(jobId).moveTo(stage, progress);
    }

    public Finding saveFinding(Finding finding) {
        return findingRepository.save(finding);
    }

    public void complete(UUID jobId) {
        load(jobId).complete();
    }

    /** userMessage는 화면에 그대로 보이므로 내부 정보(경로, 스택)를 넣지 않는다 */
    public void fail(UUID jobId, String userMessage) {
        load(jobId).fail(userMessage);
    }

    @Transactional(readOnly = true)
    public Analysis get(UUID jobId) {
        return load(jobId);
    }

    private Analysis load(UUID jobId) {
        return analysisRepository.findById(jobId)
                .orElseThrow(() -> new IllegalStateException("작업이 없습니다: " + jobId));
    }
}

package com.fivepeople.secureview.analysis;

import com.fivepeople.secureview.analysis.dto.AnalysisDtos.AnalysisResponse;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.FindingDetailResponse;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.HistoryPage;
import com.fivepeople.secureview.analysis.dto.AnalysisDtos.StatusResponse;
import com.fivepeople.secureview.user.LoginUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 분석 조회 API ②③④⑤ (민재님 담당). 로그인 필수는 SecurityConfig가 보장한다. */
@RestController
public class AnalysisQueryController {

    private final AnalysisQueryService queryService;

    public AnalysisQueryController(AnalysisQueryService queryService) {
        this.queryService = queryService;
    }

    /** ② GET /api/analyses/{jobId}/status — 화면이 1~2초마다 호출 */
    @GetMapping("/api/analyses/{jobId}/status")
    public StatusResponse status(@PathVariable UUID jobId, @AuthenticationPrincipal LoginUser me) {
        return queryService.status(jobId, me.getId());
    }

    /** ③ GET /api/analyses/{jobId} */
    @GetMapping("/api/analyses/{jobId}")
    public AnalysisResponse result(@PathVariable UUID jobId, @AuthenticationPrincipal LoginUser me) {
        return queryService.result(jobId, me.getId());
    }

    /** ④ GET /api/analyses/{jobId}/findings/{findingId} */
    @GetMapping("/api/analyses/{jobId}/findings/{findingId}")
    public FindingDetailResponse finding(@PathVariable UUID jobId, @PathVariable UUID findingId,
                                         @AuthenticationPrincipal LoginUser me) {
        return queryService.finding(jobId, findingId, me.getId());
    }

    /** ⑤ GET /api/analyses?page=0&size=20 */
    @GetMapping("/api/analyses")
    public HistoryPage history(@RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size,
                               @AuthenticationPrincipal LoginUser me) {
        return queryService.history(me.getId(), page, size);
    }
}

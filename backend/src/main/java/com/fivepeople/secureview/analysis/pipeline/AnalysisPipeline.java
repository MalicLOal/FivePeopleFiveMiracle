package com.fivepeople.secureview.analysis.pipeline;

import java.util.UUID;

/**
 * 작업 큐의 입구. "이 작업을 분석해 줘"라고 넣으면 뒤에서 처리된다.
 *
 * [성훈 님] 지금은 MockAnalysisPipeline(가짜)이 이 역할을 한다.
 * 실제 큐를 만들 때 이 인터페이스를 구현한 클래스를 하나 만들고,
 * application.yml의 secureview.pipeline 값을 "real"로 바꾸면 교체된다.
 * 진행 상황과 결과 저장은 AnalysisProgressService를 그대로 쓰면 된다.
 *
 * 2단계(커뮤니티)에서 게시글에 붙인 코드를 검사할 때도 이 입구를 그대로 쓴다.
 */
public interface AnalysisPipeline {

    void start(UUID jobId);
}

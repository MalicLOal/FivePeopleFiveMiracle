# 문서

## 메인: GitHub Action 기반 PR 코드리뷰

- **[Hunk 단위 GitHub Code Review 설계](HUNK_CODE_REVIEW_DESIGN.md)**: 프로젝트의 현재 방향. 실행 구조, Hunk 추출 규칙, `/internal/review-hunk` API, 댓글 게시 규칙, 구현 단계(Phase 1~5)
  - 설계를 바꿀 때는 문서 먼저 → 팀 채팅 공지 → 코드는 PR로

## 기존 웹 서비스 문서 (거취 논의 중)

아래는 웹에 코드를 올려 검사하던 이전 방식의 문서다. 웹을 계속 쓸지는 팀 논의 중이다.

- API 명세 (원본): Claude 문서 「개발자 커뮤니티 사이트 API 명세 (1단계: SecuReview)」
  https://claude.ai/artifact/XoBw2AWAGLnqxiN1iGbCkP
  - 형식 A(경고), 형식 B(판정), `X-Internal-Key` 같은 모듈 간 통신 규칙은 GitHub Action 방식에서도 그대로 쓴다
- 공부 자료: 「웹 서버 공부 자료」 https://claude.ai/artifact/6FSYJZg7HueHkn4SbJHRMk

### 명세와 코드 위치 대응 (backend)

| 명세 | 코드 |
| --- | --- |
| 계정 API (signup, login, logout, me, csrf) | `user/AuthController.java`, `config/SecurityConfig.java` |
| 분석 API ① 업로드 | `analysis/AnalysisUploadController.java`, `AnalysisUploadService.java` |
| 분석 API ②③④⑤ 조회 | `analysis/AnalysisQueryController.java`, `AnalysisQueryService.java` |
| 학습 API | `learn/LearnController.java`, `resources/learn/cwe-89.json` |
| 에러 응답 | `common/ErrorCode.java`, `common/GlobalExceptionHandler.java` |
| DB 테이블 | `user/User.java`, `analysis/Analysis.java`, `analysis/Finding.java` |
| 작업 큐 입구 | `analysis/pipeline/AnalysisPipeline.java` (지금은 가짜: `MockAnalysisPipeline.java`) |

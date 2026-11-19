# 문서

- **API 명세 (원본)**: Claude 문서 「개발자 커뮤니티 사이트 API 명세 (1단계: SecuReview)」
  https://claude.ai/artifact/XoBw2AWAGLnqxiN1iGbCkP
  - 명세를 바꿀 때는 문서 먼저 → 팀 채팅 공지 → 코드는 PR로
- 공부 자료: 「웹 서버 공부 자료」 https://claude.ai/artifact/6FSYJZg7HueHkn4SbJHRMk

## 명세와 코드 위치 대응 (backend)

| 명세 | 코드 |
| --- | --- |
| 계정 API (signup, login, logout, me, csrf) | `user/AuthController.java`, `config/SecurityConfig.java` |
| 분석 API ① 업로드 | `analysis/AnalysisUploadController.java`, `AnalysisUploadService.java` |
| 분석 API ②③④⑤ 조회 | `analysis/AnalysisQueryController.java`, `AnalysisQueryService.java` |
| 학습 API | `learn/LearnController.java`, `resources/learn/cwe-89.json` |
| 에러 응답 | `common/ErrorCode.java`, `common/GlobalExceptionHandler.java` |
| DB 테이블 | `user/User.java`, `analysis/Analysis.java`, `analysis/Finding.java` |
| 작업 큐 입구 | `analysis/pipeline/AnalysisPipeline.java` (지금은 가짜: `MockAnalysisPipeline.java`) |

## GitHub Hunk Code Review 설계

- [Hunk 단위 GitHub Code Review 재설계안](HUNK_CODE_REVIEW_DESIGN.md)

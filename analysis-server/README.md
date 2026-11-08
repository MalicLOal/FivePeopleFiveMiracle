# analysis-server (분석 서버) — 정성훈, 김회승

SpotBugs + FindSecBugs로 Java 코드를 분석해서 **형식 A** 배열을 돌려주는 서버.

- 만들 API: `POST /internal/analyze`, `GET /internal/health` (`docs/api.md` "모듈 간 통신")
- 결과 형식: `docs/api.md` "내부 데이터 형식 > A. 경고"
- 모든 요청에 `X-Internal-Key` 헤더 확인

웹 서버 쪽 연결: `backend/.../analysis/pipeline/AnalysisPipeline.java`를 구현한 진짜 파이프라인을 만들고
`application.yml`의 `secureview.pipeline`을 `real`로 바꾸면 가짜 파이프라인 대신 동작한다.
진행 상황·결과 저장은 `AnalysisProgressService`를 그대로 쓰면 된다.

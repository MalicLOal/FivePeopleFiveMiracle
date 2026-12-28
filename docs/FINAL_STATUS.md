# SecuReview 최종 현황 (2026-12-09)

GitHub에 PR을 올리면 바뀐 Java 코드에서 보안 문제를 찾아, 고칠 코드와 공부거리를 댓글로 다는 GitHub Action이다.
팀 서버나 GPU 없이 GitHub 러너 안에서 돌고, 필요한 것은 외부 AI API 키 하나다.

## 동작하는 것

| 부분 | 상태 | 내용 |
| --- | --- | --- |
| 정적 분석 | 동작 | Semgrep, 바뀐 Java 파일만 (컴파일 없음). SQL 삽입·명령어 삽입·경로 조작·XSS |
| AI 판정·설명·수정안 | 동작 | 러너 안 LLM 서버 + Groq API (기본 `openai/gpt-oss-120b`) |
| 줄 댓글 | 동작 | 바꿀 코드 먼저, 바뀌는 줄만 diff, 한 번에 적용(suggestion). 한 줄로 뭉친 AI 코드는 여러 줄로 펼침 |
| 수정안 자동 검사 | 동작 | 수정안을 끼워 넣고 javac 문법 검사 + Semgrep 재검사. 통과한 것만 ✅ |
| 반영률 | 동작 | 지난 커밋에서 알려 준 곳 중 이번 커밋에서 고친 곳 비율을 PR 요약에 표시 |
| 워크플로 보안 | 이 PR에서 적용 | `pull_request_target`, 검토 프로그램은 main 코드, PR 코드는 `pr-head/`에서 읽기만 |
| 외부 사용 | 공개 대기 | 저장소 비공개 → 공개(또는 Action 분리) + `v1` 태그 후 `uses: MalicLOal/FivePeopleFiveMiracle@v1` |

## 숫자

| 항목 | 결과 | 출처 |
| --- | --- | --- |
| 재현율 | 252/252 (100%) | OWASP Benchmark 504건, GPT OSS 120B (PR #9) |
| 오탐 감소 | 172/252 (68.3%). SQL 82.5% · 경로 74.6% · XSS 73.0% · 명령어 42.9% | 같은 측정 |
| AI 검토 시간 | 11초 (10회 중앙값, 10~13초) | 시험 PR #11, 2026-12-07 |
| Action 전체 시간 | 67초 (10회 중앙값, 64~76초) | 같은 측정 |
| 러너 준비 시간 (캐시 전 → 후) | 40.5초 → 20초 (10회씩 중앙값, 30~54초 → 14~29초). 캐시한 구간(Semgrep 설치 + LLM 서버 빌드)만 보면 26초 → 10초 (10회씩) | 비공개 시험 저장소, 2026-12-16~23 (PR #26) |
| Action 전체 시간 (캐시 전 → 후) | 90.5초 → 76.5초 (10회씩 중앙값, 65~112초 → 63~99초) | 같은 측정. Groq 한도 초과나 전부 판정 불가로 끝난 실행은 뺌. 67초와는 측정한 PR·날짜가 달라 직접 비교하지 않음 |
| 반영률 표시 | 수정안 1개 반영 → "2곳 중 1곳 (50%)" | 시험 PR #20, 2026-12-09 |

## GPT와 Qwen 비교 (2026-12-09)

| 항목 | GPT OSS 120B (기본) | Qwen 3.8 27B |
| --- | --- | --- |
| 정답 예제 16건 × 3회 (`llm-server/examples/cwe`의 CWE-89·78·22·79) | 48/48 | 47/48 (진짜 1건을 판정 불가로 남김) |
| 시험 PR (고칠 곳 2곳 + 가짜 1곳) | 2곳 찾음, 가짜 1곳 거름 | 같은 결과 (PR #19) |
| AI 검토 시간 (시험 PR) | 11초 (10회 중앙값) | 17초 (5회 중앙값, 13~20초) |
| 가격 (100만 토큰, 입력/출력) | $0.33 / $0.71 | $0.80 / $4.00 |
| Groq 제공 상태 | 정식 | 미리보기 (예고 없이 중단될 수 있음) |

결론: 기본 모델은 GPT OSS 120B로 둔다. Qwen은 `llm-model: qwen/qwen3.8-27b` 한 줄로 바꿔 쓰는 대안이다.
측정 워크플로는 `eval/model-compare` 브랜치의 `.github/workflows/model-compare.yml`에 있다.

## 정리 목록

**지워도 되는 브랜치** (모두 main에 병합 완료, 각 PR 화면의 "Restore branch"로 되살릴 수 있음):
`docs/contributing`, `docs/hunk-code-review-design`, `feature/docker-validation-layer`,
`hwanmin/known-issues-fix`, `hwanmin/llm-pr-review`, `hwanmin/llm-server`, `hwanmin/openai-default`, `hwanmin/owasp-results`,
`minjae/action-demo`, `minjae/connect-validation-adoption`, `minjae/docs-github-action-pivot`, `minjae/fix-indent-split-suggestion`,
`minjae/real-review-pipeline`, `minjae/review-comment-layout`, `mujin/verify-validation`, `setup/backend-initial`

**시험용 (발표 뒤 닫고 지우기)**: PR #19 `eval/qwen-pr-test`, PR #20 `eval/secure-workflow-test`, 브랜치 `eval/model-compare`.
PR #11 `demo/securereview-pr-test`는 발표 시연용으로 남긴다.

**팀이 정할 것** (코드는 지우지 않았다):

| 폴더 | 지금 | 제안 |
| --- | --- | --- |
| `analysis-server/` (SpotBugs) | Action에서 안 씀 | 보관용 태그를 단 뒤 삭제, 또는 `archive/`로 이동 |
| `backend/`, `frontend/` (웹) | Action에서 안 씀 | 결과 모아 보기 화면으로 쓸 계획이 없으면 같은 방식으로 정리 |
| `verify/`, `validation_layer/` | 핵심 부품은 `.github/scripts/securereview`의 `validation/`로 옮겨 연결됨 | 남은 Python 초안은 정리 |

## 남은 일

1. 이 PR 병합 → `pull_request_target`은 main에 들어가야 동작한다 (시험 PR #20에서 같은 단계를 `pull_request`로 확인함)
2. 저장소 공개 여부 결정 → 공개하면 `v1` 태그
3. 동기 6~10명 비교 실험 (SpotBugs 결과만 vs SecuReview 댓글) 으로 반영률 차이 측정
4. 준비 시간 33초(Semgrep 설치 16초 + LLM 서버 켜기 17초) 줄이기 → PR #26에서 캐시 적용 (준비 40.5초 → 20초, 10회씩 중앙값)

# securereview: GitHub Action 본체: 강민재

PR이 열리면 바뀐 Java 코드를 Hunk(변경 덩어리) 단위로 나눠 검토하고,
진짜 취약점으로 판정된 줄에 인라인 댓글을 단다. 설계: [docs/HUNK_CODE_REVIEW_DESIGN.md](../../../docs/HUNK_CODE_REVIEW_DESIGN.md)

**지금 상태: 데모.** 검토기는 정규식으로 흉내만 내는 가짜(`FakeReviewer`)다. 외부 AI 검토기를 끼우면 진짜가 된다.

## 흐름

```text
PR 이벤트 → .github/workflows/securereview.yml
  1. Diff 받기                     GitHubClient.pullRequestDiff
  2. 파일·Hunk로 나누기             DiffParser (새 파일 기준 줄 번호 계산)
  3. 검토할 Hunk 고르기             HunkFilter (Java만, 삭제만/주석만·이 폴더 제외, 한도 20파일·20Hunk)
  4. Hunk마다 검토                  Reviewer  ← 외부 AI 검토기가 들어갈 자리
  5. 결과 검사·분류                 ResultValidator (인라인 / 위치 확인 필요 / 오탐 / 판정 불가)
  6. Hunk마다 댓글 하나 게시 (중복 제외)   ReviewRunner.postInline
  내내: 진행 상황 댓글 갱신 → 끝나면 요약으로 바뀜   StatusReporter
```

## 댓글 규칙

**읽는 사람은 초급 개발자다.** 모든 댓글은 해요체로, 전문 용어는 풀어서 쓴다.

| 댓글 | 위치 | 내용 |
|---|---|---|
| Hunk 댓글 | Files changed 탭. Hunk의 첫 추가 줄 ~ 마지막 추가 줄 범위 (`start_line`~`line`), 변경 덩어리 바로 아래 | 취약점마다: 무엇이 문제인가요 → 💡 용어 풀이 → 어떻게 고치나요 → 바뀌는 줄만 보여 주는 `diff`. 마지막에 **한 번에 적용하기** (GitHub `suggestion` 블록, Commit suggestion 버튼) |
| 요약 댓글 | PR 대화 탭 (진행 상황 댓글이 바뀜) | 건수 표, 위치 확인 필요·검토 실패·판정 불가·오탐·건너뜀, 맨 끝에 **📚 이번 PR로 공부하면 좋은 것**(종류별 개념·공부할 것·참고 자료)과 **🧭 앞으로 이렇게 해 보세요** |

- 한 번에 적용하기는 고친 코드가 모두 댓글 범위 안에 있고, 범위가 30줄 이하일 때만 넣는다. 아니면 "직접 반영하기" 안내만 남긴다
- 공부거리와 습관은 검토기 응답과 상관없이 `LearningGuide.java`의 고정 내용에서 나온다. 새 취약점 종류는 거기에 추가한다

## 실행

```powershell
cd .github/scripts/securereview
.\gradlew.bat test                 # 테스트 31개
.\gradlew.bat run --args="demo"    # 가짜 PR로 전체 흐름 시험
```

데모 결과는 `build/demo-output/`에 생긴다.

| 파일 | 내용 |
|---|---|
| `status-history.md` | 진행 상황 댓글이 바뀐 순서 (수집 → Hunk 1/4 … → 게시 → 요약) |
| `final-status.md` | 마지막 요약 댓글 |
| `inline-comments.md` | Hunk에 단 댓글 (고친 코드, 한 번에 적용하기 포함) |

데모는 같은 커밋으로 두 번 실행해서, 두 번째에는 인라인 댓글을 다시 달지 않는 것까지 보여 준다.
콘솔 한글이 깨지면 먼저 `chcp 65001`을 실행한다.

## 가짜 PR (`demo/`)

`sample-pr.diff`는 임시 저장소에서 실제 `git diff`로 만든 것이고, `head/`는 변경 후 파일이다.

| 파일 | 들어 있는 상황 | 기대 결과 |
|---|---|---|
| `UserDao.java` | SQL 문자열 이어 붙이기 / 주석만 바뀜 / 메서드 삭제만 | 31~36번 줄 Hunk 댓글 (34번 줄 문제 + PreparedStatement로 고친 코드) / 건너뜀 / 건너뜀 |
| `CommandRunner.java` (새 파일) | `exec("zip " + 입력)` / 비밀번호 문자열 / 상수만 이어 붙인 SQL | 1~22번 줄 Hunk 댓글 (12번 줄 문제 + ProcessBuilder로 고친 코드) / 판정 불가 / 오탐 추정 |
| `ReportService.java` | `SR_FAKE_FAIL` / `SR_FAKE_OUTSIDE` | 검토 실패 / 위치 확인 필요 |
| `README.md`, `application.yml` | Java 아님 | 건너뜀 |

가짜 검토기 시험용 표시(`SR_FAKE_FAIL`, `SR_FAKE_OUTSIDE`, `SR_FAKE_FP`, `SR_FAKE_SLOW`)는 `FakeReviewer.java` 주석에 설명이 있다.

## 팀 LLM 서버로 검토하기 (`llm-server` 검토기)

`LlmServerReviewer`가 LLM 서버의 `POST /internal/review-hunk`를 부른다 (설계 문서 6절 형식 + `fix`).
LLM 서버 쪽 API가 준비되면 다음만 하면 된다.

1. 저장소 Settings → Secrets and variables → Actions에 `SR_LLM_URL`(예: `http://서버주소:8081`), `SR_INTERNAL_KEY` 추가
2. 워크플로에서 `SR_REVIEWER: llm-server`로 바꾸고, `SR_LLM_URL`·`SR_INTERNAL_KEY` 줄의 주석을 푼다

| 상황 | 동작 |
|---|---|
| 200 + 올바른 JSON | 결과를 그대로 검사·분류 |
| 400/401/503 등 | 그 Hunk만 검토 실패. 요약에는 `error: message`만 보인다 (응답 전체를 싣지 않음) |
| 85초 안에 답 없음 | 그 Hunk만 검토 실패 ("답하지 않았어요") |
| `findings`가 배열이 아님 | 그 Hunk만 검토 실패 |

> GitHub Actions는 클라우드에서 돈다. 팀 GPU PC의 LLM 서버에 닿으려면 공개 주소·터널·self-hosted runner 중 하나가 필요하다 (팀 결정 필요).

## 다른 검토기를 끼우는 방법 (외부 AI API 등)

1. `review/Reviewer`를 구현한다. 입력은 `HunkReviewRequest`(Hunk, 추가된 줄과 줄 번호, 파일 전체), 출력은 `HunkReviewResponse`
2. `Main.chooseReviewer`에 이름을 추가한다
3. 워크플로의 `SR_REVIEWER`를 그 이름으로 바꾸고, API 키는 저장소 Secrets에 넣어 `env`로 넘긴다

지켜야 할 것
- `sourceCode`는 프롬프트에 구분자로 감싸 **데이터로만** 넣는다 (코드 안의 지시를 따르지 않게)
- `verdict`는 `TRUE_POSITIVE` / `LIKELY_FALSE_POSITIVE` / `UNDECIDED`만. 다른 값은 판정 불가로 처리된다
- `line`은 head 기준 새 파일 줄 번호. 추가된 줄이 아니면 줄 댓글 대신 요약에 들어간다
- `explanation`(무엇이 문제이고 왜 위험한지)과 `suggestion`(어떻게 고치는지)은 **초급 개발자가 읽는다**. 해요체, 쉬운 말, 공격 예시 한 개 정도
- `fix`에 바로 반영할 수 있는 고친 코드를 넣는다: `{"startLine": 34, "endLine": 35, "code": "들여쓰기까지 포함한 대체 코드"}`. head 파일의 startLine~endLine 줄을 code로 바꾼다는 뜻이다. 만들 수 없으면 `null`
  - 예: SQL 이어 붙이기 → `PreparedStatement` + `setString`, `Runtime.exec("cmd " + x)` → 입력 검사 + `ProcessBuilder`
  - 고친 코드가 Hunk 밖까지 걸치면 버튼(한 번에 적용하기)은 빠지고 diff만 보인다
  - 설계 문서 6절 응답 형식에 이 필드가 추가된 것이다. LLM 서버 `/internal/review-hunk`도 같은 필드를 돌려줘야 한다
- 같은 결과는 같은 `id`를 돌려줘야 재실행 때 중복 댓글이 안 생긴다
- 한 Hunk에 90초를 넘기면 그 Hunk는 "시간 초과"로 요약에 남는다 (`ReviewRunner.Settings`)

## 실패 처리

| 상황 | 동작 |
|---|---|
| 검토기가 한 Hunk에서 실패·시간 초과 | 그 Hunk만 "검토하지 못한 변경"으로 요약 (안전하다는 뜻이 아님을 표시). 단계는 성공 |
| GitHub가 특정 줄 댓글을 거절 (422) | 하나씩 다시 달고, 안 되는 것만 요약으로 옮김 |
| 쓰기 권한 없음 (포크 PR) | 검토는 끝까지 하고, Actions 실행 화면 요약에 결과를 남긴 뒤 단계를 실패로 표시 |
| Diff를 못 받음 | 상태 댓글을 "검토를 마치지 못했습니다"로 바꾸고 단계 실패 |

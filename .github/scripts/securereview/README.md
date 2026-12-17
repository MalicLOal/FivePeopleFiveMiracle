# securereview: GitHub Action 본체: 강민재

PR이 열리면 바뀐 Java 코드를 Hunk(변경 덩어리) 단위로 나눠 검토하고,
진짜 취약점으로 판정된 줄에 인라인 댓글을 단다. 설계: [docs/HUNK_CODE_REVIEW_DESIGN.md](../../../docs/HUNK_CODE_REVIEW_DESIGN.md)

**지금 상태:** 저장소 Secrets에 `LLM_API_KEY`가 있으면 진짜 검토(Semgrep 정적 분석 → LLM 서버 판정), 없으면 가짜 검토기(`FakeReviewer`)로 흐름만 보여 준다.

## 흐름

```text
PR 이벤트 → .github/workflows/securereview.yml
  0-1. 정적 분석                   ci/run-semgrep.sh (바뀐 Java 파일만, rules/secureview-java.yml) → SARIF
  0-2. LLM 서버 켜기                ci/start-llm-server.sh (러너 안 127.0.0.1:8081, 외부 AI API)
  1. Diff 받기                     GitHubClient.pullRequestDiff
  2. 파일·Hunk로 나누기             DiffParser (새 파일 기준 줄 번호 계산)
  3. 검토할 Hunk 고르기             HunkFilter (Java만, 삭제만/주석만·이 폴더 제외, 한도 20파일·20Hunk)
  3-1. Hunk에 경고 붙이기           StaticFindings.forHunk (SarifReader가 읽은 경고 중 추가된 줄에 걸린 것만)
  4. Hunk마다 검토                  Reviewer: LlmServerReviewer (경고 없는 Hunk는 부르지 않음) / FakeReviewer
  5. 결과 검사·분류                 ResultValidator (인라인 / 위치 확인 필요 / 오탐 / 판정 불가)
  6. Hunk마다 댓글 하나 게시 (중복 제외)   ReviewRunner.postInline
  내내: 진행 상황 댓글 갱신 → 끝나면 요약으로 바뀜   StatusReporter
```

## 수정안 자동 검사와 반영률 (채무진 님 검증 부품 연결)

**수정안 자동 검사** (`validation/FixChecker`, `SemgrepAnalyzer` → `SuggestionValidator`)
- AI가 만든 고친 코드를 파일에 끼워 넣고 ① Java 문법 검사 ② 같은 Semgrep 규칙으로 다시 검사한다
- 원래 경고가 사라지고 새 경고가 없으면 댓글에 **✅ 자동 검사 통과**, 아니면 코드를 숨기고 이유만 남긴다 (🚫)
- 고친 코드는 실행하지 않는다. `SR_SEMGREP_RULES`(규칙 파일)와 `semgrep` 명령이 없으면 검사하지 않고 "빌드 확인 안 함" 문구만 붙인다
- 수정안 하나에 Semgrep 한 번(2~4초). PR 하나에 최대 12개

**반영률** (`validation/AdoptionTracker` → `WarningSnapshot`, `AdoptionMetrics`)
- 이번에 "고치세요"라고 한 곳을 PR 요약 댓글 끝에 숨은 표시(`<!-- securereview-proposed:... -->`)로 남긴다
- 다음 커밋에서 그 댓글을 덮어쓰기 전에 읽고, 이번 Semgrep 결과와 비교해 요약에 **📈 지난 리뷰 반영률**을 보여 준다
- "고쳤다"는 LLM 판단이 아니라 Semgrep으로 센다. 같은 파일·CWE·코드(공백 제외)의 경고가 없어졌으면 고친 것. 줄 번호는 보지 않아 위쪽 코드가 바뀌어도 맞게 센다
- 이번 PR에서 빠진 파일의 경고는 "확인 못 함"으로 따로 센다. 서버나 저장소는 필요 없다
- 12/6 PR #11 시험: 3곳 중 SQL 1곳을 고친 커밋 → "3곳 중 1곳을 고쳤어요 (반영률 33%)"

## 댓글 규칙

**읽는 사람은 초급 개발자다.** 모든 댓글은 해요체로, 전문 용어는 풀어서 쓴다.

| 댓글 | 위치 | 내용 |
|---|---|---|
| Hunk 댓글 (Hunk 단위 리뷰) | Files changed 탭. **고칠 줄만** 감싼 범위 (`start_line`~`line`, Hunk 안으로 제한) | 처음 보는 사람도 바로 고칠 수 있게: 고칠 곳마다 **👉 이렇게 바꾸세요**(한 줄) → 바뀌는 줄만 보여 주는 `diff`(앞뒤 3줄 포함, AI가 만든 코드라 빌드 확인 안내) → **🧐 왜 바꿔야 하나요?**(짧게). 마지막에 **한 번에 적용하기** (GitHub `suggestion` 블록, 바뀌는 줄만 다시 씀) |
| 요약 댓글 (PR 단위 리뷰) | PR 대화 탭. 줄 댓글(리뷰)을 단 뒤 새로 달아서 **맨 마지막**에 보인다 | 한 줄 결론 → 🔴 고칠 곳 한눈에 보기(바꿀 코드는 Hunk 댓글로 안내) → 주의할 점(검토 실패 등) → **📚 이번 PR로 공부하면 좋은 것**(종류별 개념·공부할 것·참고 자료) → **🧭 앞으로 이렇게 해 보세요** → 판정 불가·오탐·통계(접어 둠) |

- LLM 서버는 함수 전체를 고친 코드(`fix`)로 보내므로, Action이 앞뒤의 바뀌지 않은 줄을 잘라 바뀌는 줄만 보여 준다 (`CodeFix.trimmedAgainst`). 모델이 맨 앞 칸부터 쓴 코드는 원래 들여쓰기에 맞춘 뒤 자른다
- 한 Hunk 안에서 고칠 곳 사이에 안 바뀌는 줄이 2줄보다 많으면 댓글을 나눈다 (`CommentFormatter.groupByFix`). 한 번에 적용하기가 그 사이 코드까지 통째로 다시 쓰지 않게 하려는 것
- 한 번에 적용하기는 고친 코드가 모두 댓글 범위 안에 있고, 범위가 30줄 이하일 때만 넣는다. 아니면 "직접 반영하기" 안내만 남긴다
- 공부거리와 습관은 검토기 응답과 상관없이 `LearningGuide.java`의 고정 내용에서 나온다. 새 취약점 종류는 거기에 추가한다

## 정적 분석 (Semgrep + SARIF)

- 처음에 쓰던 SpotBugs + FindSecBugs는 **컴파일이 필요**해서 Action에서 쓰기 어려웠다(의존성, 빌드 도구가 저장소마다 다름).
  그래서 소스만 보고 검사하는 **Semgrep**을 기본으로 쓴다.
- 규칙은 [`rules/secureview-java.yml`](rules/secureview-java.yml)에 직접 썼다. LLM 서버가 판정할 수 있는 4종류만 넣었다:
  SQL 삽입(CWE-89), 명령어 삽입(CWE-78), 경로 조작(CWE-22), XSS(CWE-79).
  "위험한 함수에 상수가 아닌 값이 들어가는 곳"을 일부러 넓게 잡고, 진짜인지는 LLM 서버가 거른다.
  Semgrep 회사가 관리하는 규칙 모음(`p/java`)은 라이선스(Semgrep Rules License)가 따로 있어서 기본값으로 넣지 않았다.
- Action은 도구가 아니라 **SARIF 파일**만 본다([`SarifReader`](src/main/java/secureview/action/analysis/SarifReader.java)).
  CodeQL, PMD, SpotBugs도 SARIF를 낼 수 있어서 도구를 바꿔도 Java 코드는 그대로다. CWE가 없는 경고는 LLM 서버가 판정할 수 없어서 버린다.
- 정적 분석 단계가 실패하면 PR 요약 맨 위에 "정적 분석 결과를 쓰지 못해서 실제 검토를 하지 못했어요"라고 크게 알린다(안전하다는 뜻으로 오해하지 않게).

규칙 시험 (Python 필요):

```bash
pip install semgrep
semgrep --config rules/secureview-java.yml --metrics=off ../../../llm-server/examples/cwe
```

## 저장소 설정 (진짜 검토 켜기)

Settings → Secrets and variables → Actions

| 종류 | 이름 | 값 |
|---|---|---|
| Secret | `LLM_API_KEY` | 외부 AI API 키. Groq는 https://console.groq.com/keys 에서 무료로 만들 수 있다 |
| Variable (선택) | `SR_LLM_BASE_URL` | 기본 `https://api.groq.com/openai/v1` |
| Variable (선택) | `SR_LLM_MODEL` | 기본 `openai/gpt-oss-120b` |

- 내부 키(`SR_INTERNAL_KEY`)는 실행할 때마다 새로 만들고 로그에서 가린다. 따로 넣을 필요 없다.
- 실행 결과 화면의 **Artifacts → securereview-logs**에 Semgrep 결과(SARIF)와 LLM 서버 로그가 7일 동안 남는다.
- 저장소 주인·팀원(OWNER, MEMBER, COLLABORATOR)이 아닌 사람이 올린 PR: 공개 저장소에서 Groq 무료 한도를 지키려고 LLM을 부르지 않고 가짜 검토기로 흐름만 보여 준다.

## 실행

```powershell
cd .github/scripts/securereview
.\gradlew.bat test                 # 테스트 45개
.\gradlew.bat run --args="demo"    # 가짜 PR + 가짜 검토기로 전체 흐름 시험
```

진짜 LLM 서버로 데모하기: 다른 창에서 `llm-server`를 켜고(llm-server/README.md "무료 외부 API(Groq)로 실행"), 아래처럼 실행한다.
정적 분석 결과는 `demo/semgrep.sarif`(데모 파일을 Semgrep으로 검사한 결과)를 쓴다.

```powershell
$env:SR_REVIEWER = 'llm-server'
$env:SR_LLM_URL = 'http://127.0.0.1:8081'
$env:SR_INTERNAL_KEY = 'llm-server를 켤 때 쓴 값'
.\gradlew.bat run --args="demo"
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
| `UserDao.java` | SQL 문자열 이어 붙이기 / 주석만 바뀜 / 메서드 삭제만 | 34~35번 줄 Hunk 댓글 (35번 줄 문제 + PreparedStatement로 고친 코드) / 건너뜀 / 건너뜀 |
| `CommandRunner.java` (새 파일) | `exec("zip " + 입력)` / 비밀번호 문자열 / 상수만 이어 붙인 SQL | 12번 줄 Hunk 댓글 (ProcessBuilder로 고친 코드) / 판정 불가 / 오탐 추정 |
| `ReportService.java` | `SR_FAKE_FAIL` / `SR_FAKE_OUTSIDE` | 검토 실패 / 위치 확인 필요 |
| `README.md`, `application.yml` | Java 아님 | 건너뜀 |

가짜 검토기 시험용 표시(`SR_FAKE_FAIL`, `SR_FAKE_OUTSIDE`, `SR_FAKE_FP`, `SR_FAKE_SLOW`)는 `FakeReviewer.java` 주석에 설명이 있다.

## LLM 서버 검토기 (`llm-server`)

`LlmServerReviewer`가 LLM 서버의 `POST /internal/review-hunk`를 부른다. 요청에는 Hunk와 파일 전체 외에
**그 Hunk의 추가된 줄에 걸린 정적 분석 경고(형식 A)** 와 남은 시간 예산(`budgetSec`)이 들어간다.
LLM 서버는 이 경고만 판정하므로, 경고가 없는 Hunk는 아예 보내지 않는다(외부 API 무료 한도 절약).

워크플로가 같은 러너 안에 LLM 서버를 켜고 `SR_LLM_URL`, `SR_INTERNAL_KEY`를 넘겨주므로 따로 설정할 것은 없다.
팀 GPU PC의 Ollama 서버를 쓰고 싶으면 `start-llm-server.sh` 대신 그 서버 주소를 `SR_LLM_URL`로 넘기면 된다
(단, GitHub 러너에서 닿을 수 있는 주소여야 한다).

| 상황 | 동작 |
|---|---|
| 200 + 올바른 JSON | 결과를 그대로 검사·분류. `rateLimited: true`면 요약에 "무료 사용 한도" 안내 |
| 400/401/503 등 | 그 Hunk만 검토 실패. 요약에는 `error: message`만 보인다 (응답 전체를 싣지 않음) |
| 85초 안에 답 없음 | 그 Hunk만 검토 실패 ("답하지 않았어요") |
| `findings`가 배열이 아님 | 그 Hunk만 검토 실패 |
| LLM 서버를 켜지 못함 | Hunk마다 "LLM 서버를 켜지 못했어요"로 검토 실패 (실행 전체는 계속) |
| PR 전체 시간 예산(기본 300초)을 다 씀 | 남은 Hunk는 검토 실패 + 요약에 PR을 나눠 올리라는 안내 |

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

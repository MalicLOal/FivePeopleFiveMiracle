# FivePeopleFiveMiracle — SecuReview

**SecuReview: GitHub Action으로 돌아가는 LLM 기반 코드 보안 리뷰.**
Pull Request가 열리면 GitHub Action이 바뀐 코드만 Hunk(변경 덩어리) 단위로 나누고,
정적 분석(Semgrep)이 찾은 경고를 LLM이 진짜인지 판정한 뒤
진짜 취약점으로 판정된 줄에 초급 개발자용 설명과 고치는 방법을 PR 인라인 댓글로 단다.

## GitHub Action으로 쓰기 (3단계)

1. **AI 키 받기**: [Groq](https://console.groq.com)에 가입해 API 키를 만든다 (무료 플랜으로 시작 가능).
2. **키 등록**: 쓰려는 저장소의 Settings → Secrets and variables → Actions → **Secrets**에 `LLM_API_KEY`로 넣는다.
3. **설정 파일 넣기**: 저장소에 `.github/workflows/securereview.yml`을 만들고 아래를 붙여 넣는다.

```yaml
name: SecuReview
on:
  pull_request:
    types: [opened, synchronize, reopened, ready_for_review]

permissions:
  contents: read
  pull-requests: write
  issues: write

jobs:
  review:
    if: github.event.pull_request.draft == false
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          ref: ${{ github.event.pull_request.head.sha }}
      - uses: MalicLOal/FivePeopleFiveMiracle@v1
        with:
          github-token: ${{ secrets.GITHUB_TOKEN }}
          llm-api-key: ${{ secrets.LLM_API_KEY }}   # 없으면 가짜 검토기로 흐름만 보여 줌
```

이제 PR을 올릴 때마다 저절로 돈다.

```text
PR 올림 → Semgrep이 의심 줄 찾기 → AI가 진짜인지 판정 → 고칠 코드 작성 → 자동 검사(문법·Semgrep 재검사)
       → 줄 댓글(바꿀 코드 + 한 번에 적용하기) → 맨 아래 PR 요약(반영률·공부거리)
```

> **⚠️ 공개 전 확인**: 지금 이 저장소는 비공개(private)라서 다른 계정의 저장소에서는 `uses: MalicLOal/FivePeopleFiveMiracle@v1`이 동작하지 않는다.
> 저장소를 공개하거나(또는 Action 부분만 공개 저장소로 분리) `v1` 태그를 단 뒤부터 다른 사람이 쓸 수 있다.

**팀 서버나 GPU가 필요 없다.** Action이 GitHub 러너 안에서 정적 분석(Semgrep)을 돌리고, LLM 서버를 잠깐 켜서
외부 AI API(OpenAI 형식, 기본 Groq `openai/gpt-oss-120b`)로 판정한다. 필요한 것은 API 키 하나뿐이다.

| 입력 | 기본값 | 설명 |
| --- | --- | --- |
| `github-token` | (필수) | 댓글을 다는 토큰 |
| `llm-api-key` | 없음 | 외부 AI API 키. **비우면 가짜 검토기**(보안 판단에 쓰면 안 됨) |
| `llm-base-url` | `https://api.groq.com/openai/v1` | OpenAI 형식 API 주소 (OpenAI 등 다른 회사로 바꿀 수 있음) |
| `llm-model` | `openai/gpt-oss-120b` | 모델 이름. Qwen은 `qwen/qwen3.8-27b` (Groq 미리보기 모델) |
| `semgrep-config` | Action에 들어 있는 규칙 | 다른 Semgrep 규칙을 쓰고 싶을 때 |
| `review-budget-sec` | `300` | PR 한 번의 AI 검토 시간 예산(초) |

### 이 저장소 자체의 워크플로 (보안)

이 저장소는 `.github/workflows/securereview.yml`로 돈다. 저장소를 공개로 바꾼 뒤(2026-12-17), GitHub가 공개 저장소의
`pull_request_target`을 기본으로 막아서 **`pull_request`** 로 돈다.
검토 프로그램(`.github/scripts`, `llm-server`)은 **PR의 기준 커밋(main) 코드**로 받고,
PR 코드는 `pr-head/` 폴더에 받아 **읽기만** 한다(Semgrep 검사, 줄 읽기, `javac -proc:none` 문법 검사).
포크에서 온 PR에는 GitHub가 API 키를 주지 않으므로 키가 샐 길이 없고, 이때는 가짜 검토기로 흐름만 보여 준다.
진짜 검토(LLM 호출)는 저장소 주인·팀원이 올린 PR에만 한다(Groq 무료 한도 보호).
워크플로를 고칠 때 **PR 코드를 빌드하거나 실행하는 단계를 넣으면 안 된다.**

> **방향 변경 안내**
> 처음에는 웹에 코드를 올려 검사하는 사이트로 시작했지만, 지금은 **GitHub Action 기반 PR 코드리뷰**가 프로젝트의 메인이다.
> 설계: [docs/HUNK_CODE_REVIEW_DESIGN.md](docs/HUNK_CODE_REVIEW_DESIGN.md)
> 기존 웹 서비스(`backend/`, `frontend/`)를 계속 쓸지, 결과 보기용으로만 남길지, 정리할지는 **팀 논의 중**이다.

## 동작 흐름

```text
Pull Request (opened / synchronize / reopened / ready_for_review)
  -> 정적 분석: Semgrep으로 바뀐 Java 파일만 검사 (컴파일 없음) → SARIF 파일
  -> GitHub Action: 변경 파일과 Hunk 수집, Java 변경 줄만 골라냄
  -> SARIF 경고 중 각 Hunk의 추가된 줄에 걸린 것만 붙임 (경고 없는 Hunk는 AI를 부르지 않음)
  -> llm-server (같은 러너 안): POST /internal/review-hunk 로 경고 판정
  -> TRUE_POSITIVE만 해당 줄에 인라인 댓글, 나머지는 요약 댓글
```

정적 분석 결과는 공통 형식 **SARIF**로 받는다. Semgrep, CodeQL, PMD, SpotBugs 모두 SARIF를 낼 수 있어서,
정적 분석 도구를 바꿔도 Action 코드는 그대로 쓴다 (`SR_SARIF`에 파일 경로만 바꾸면 됨).

## 폴더 구조와 담당

| 폴더 | 내용 | 담당 | 상태 |
| --- | --- | --- | --- |
| `.github/` | GitHub Action 워크플로, Hunk 추출·정적 분석(SARIF) 연결·댓글 게시 코드, Semgrep 규칙 | 강민재 | 완료 (진짜 검토, 수정안 자동 검사, 반영률) |
| `llm-server/` | LLM 서버. 판정 `/internal/judge`, Hunk 검토 `/internal/review-hunk`, 외부 AI API(OpenAI 형식) 기본 | 유환민 | 완료 (v1.3.1) |
| `analysis-server/` | 정적 분석 (SpotBugs + FindSecBugs) | 정성훈, 김회승 | Action에서는 쓰지 않음 (컴파일이 필요해 Semgrep으로 대체). Semgrep 규칙은 `.github/scripts/securereview/rules/` |
| `verify/` | 재검증 모듈 (S7) | 채무진 | 핵심 부품(SuggestionValidator 등)은 `.github/scripts/securereview`의 `validation/`로 옮겨 연결됨 |
| `validation_layer/` | 입력·결과 형식 검사 (Python) | 채무진 | 초안 |
| `backend/` | 웹 서버 (Spring Boot 4.1, Java 17) | 강민재, 정성훈 | 거취 논의 중 |
| `frontend/` | 화면 (Vue 3) | 강민재 | 거취 논의 중 |
| `docs/` | 설계 문서, API 명세 링크 | 전체 | |

문서 안내: [docs/README.md](docs/README.md) · 최종 현황과 정리 목록: [docs/FINAL_STATUS.md](docs/FINAL_STATUS.md)

---

아래는 **기존 웹 서비스(`backend/`)** 실행 방법이다. 웹의 거취가 정해지면 갱신한다.

## 필요한 것

- JDK 17 (Eclipse Temurin), `JAVA_HOME` 설정
- Node.js 22.18 이상 또는 24.12 이상 (화면)
- IntelliJ IDEA 또는 VS Code

## 웹 서버 실행 (backend)

**IntelliJ**: `backend` 폴더를 열기 → Gradle 로딩이 끝날 때까지 기다리기 →
`SecureviewApplication.java`의 ▶ 버튼

**명령어** (PowerShell):

```powershell
cd backend
.\gradlew.bat bootRun      # 서버 켜기 → http://localhost:8080
.\gradlew.bat test         # 테스트 9개 실행
```

처음 실행할 때 Gradle과 부품을 내려받느라 몇 분 걸린다.

### 지금 상태 (11/8)

- 회원가입·로그인·로그아웃, 분석 업로드·진행·결과·상세·내 기록, CWE-89 학습 API 동작
- **분석은 가짜 파이프라인**(`secureview.pipeline: mock`)이 대신한다.
  SQL을 문자열로 이어 붙인 줄을 찾아 가짜 경고를 만들고, 설명에 `[가짜 판정]`이 붙는다.
  분석 서버·LLM 서버가 준비되면 진짜 파이프라인으로 교체 (`analysis-server/README.md` 참고)
- DB는 H2 파일(`backend/data/`), 업로드 파일은 `backend/uploads/`. 둘 다 Git에 올라가지 않는다

### API 직접 불러보기 (curl)

```powershell
# 1) CSRF 쿠키 받기 (쿠키는 cj.txt에 저장)
curl.exe -c cj.txt -b cj.txt http://localhost:8080/api/auth/csrf
# 2) cj.txt 안의 XSRF-TOKEN 값을 아래 <토큰>에 넣기
curl.exe -c cj.txt -b cj.txt -H "X-XSRF-TOKEN: <토큰>" -H "Content-Type: application/json" `
  -d '{\"username\":\"minjae01\",\"password\":\"password123\",\"nickname\":\"민재\"}' `
  http://localhost:8080/api/auth/signup
```

## 협업 규칙

**처음이면 [CONTRIBUTING.md](CONTRIBUTING.md)부터 읽기** (clone, 브랜치, 커밋, PR, 충돌 해결까지 IntelliJ 기준으로 정리)

- 각자 자기 폴더에서 작업하고, `main`에 바로 올리지 말고 브랜치 → PR
- API 모양을 바꾸려면 명세 문서 먼저 고치고 팀에 공지
- 비밀번호·키 같은 비밀값은 절대 커밋하지 않기 (환경변수로)

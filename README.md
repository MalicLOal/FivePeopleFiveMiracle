# FivePeopleFiveMiracle — SecuReview

**SecuReview: GitHub Action으로 돌아가는 LLM 기반 코드 보안 리뷰.**
Pull Request가 열리면 GitHub Action이 바뀐 코드만 Hunk(변경 덩어리) 단위로 나누고,
정적 분석(SpotBugs + FindSecBugs)과 팀 서버의 LLM(Ollama + Qwen2.5-Coder)으로 검토한 뒤
진짜 취약점으로 판정된 줄에 PR 인라인 댓글을 단다.

## GitHub Action 진입점 (프로토타입)

저장소 루트의 [`action.yml`](action.yml)은 현재 리뷰 실행기를 호출하는 composite Action이다.
아래 예시처럼 PR 워크플로에서 사용할 수 있다.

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
      - uses: OWNER/REPOSITORY@<release-tag>
        with:
          github-token: ${{ secrets.GITHUB_TOKEN }}
```

**현재 진입점은 가짜 검토기를 실행하는 프로토타입이다. 실제 정적 분석이나 LLM 검토를 수행하지 않으므로,
보안 판단이나 머지 차단에 사용하면 안 된다.** 정적 분석 및 LLM 연동은 별도 구현 후 이 진입점에 연결한다.

> **방향 변경 안내**
> 처음에는 웹에 코드를 올려 검사하는 사이트로 시작했지만, 지금은 **GitHub Action 기반 PR 코드리뷰**가 프로젝트의 메인이다.
> 설계: [docs/HUNK_CODE_REVIEW_DESIGN.md](docs/HUNK_CODE_REVIEW_DESIGN.md)
> 기존 웹 서비스(`backend/`, `frontend/`)를 계속 쓸지, 결과 보기용으로만 남길지, 정리할지는 **팀 논의 중**이다.

## 동작 흐름

```text
Pull Request (opened / synchronize / reopened / ready_for_review)
  -> GitHub Action: 변경 파일과 Hunk 수집, Java 변경 줄만 골라냄
  -> analysis-server: 변경된 Java 파일 정적 분석
  -> llm-server: POST /internal/review-hunk 로 Hunk 검토
  -> TRUE_POSITIVE만 해당 줄에 인라인 댓글, 나머지는 요약 댓글
```

## 폴더 구조와 담당

| 폴더 | 내용 | 담당 | 상태 |
| --- | --- | --- | --- |
| `.github/` | GitHub Action 워크플로와 Hunk 추출·댓글 게시 코드 | 강민재 | 데모 동작, 가짜 검토기 (설계 Phase 1, 4 / PR #7) |
| `llm-server/` | LLM 서버. `/internal/judge` 동작, Hunk 검토 API `/internal/review-hunk` 추가 예정 | 유환민 | 진행 중 (설계 Phase 2) |
| `analysis-server/` | 정적 분석 (SpotBugs + FindSecBugs) | 정성훈, 김회승 | 진행 중 (설계 Phase 3) |
| `verify/` | 재검증 모듈 (S7) | 채무진 | 아직 없음 |
| `validation_layer/` | 입력·결과 형식 검사 (Python) | 채무진 | 초안 |
| `backend/` | 웹 서버 (Spring Boot 4.1, Java 17) | 강민재, 정성훈 | 거취 논의 중 |
| `frontend/` | 화면 (Vue 3) | 강민재 | 거취 논의 중 |
| `docs/` | 설계 문서, API 명세 링크 | 전체 | |

문서 안내: [docs/README.md](docs/README.md)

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

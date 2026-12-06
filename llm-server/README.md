# llm-server (LLM 서버) — 유환민

정적 분석 경고가 진짜 취약점인지 LLM으로 판정하고, 설명과 수정 방향을 만드는 서버. 현재 v1.3.1.

- PR 검토: GitHub Action이 `POST /internal/review-hunk`로 헝크 하나와 그 헝크에 걸린 경고를 보내면 판정 결과를 돌려준다.
- LLM은 기본으로 OpenAI 형식 외부 API(무료 Groq의 OpenAI `gpt-oss-120b`)를 쓴다. 로컬 Ollama는 `SR_LLM_PROVIDER=ollama`로 고른다.
- 판정 값은 `TRUE_POSITIVE` / `LIKELY_FALSE_POSITIVE` / `UNDECIDED` 세 가지다.
- 검사할 코드는 구분자로 감싸 **데이터로만** 넘긴다 (프롬프트 인젝션 방지).
- Spring 없이 순수 Java 17로 만들었다.

| 문서 | 내용 |
|---|---|
| [docs/TEAM_API.md](docs/TEAM_API.md) | **호출 방법.** 요청·응답 형식, 오류, 명세와 다른 점 |
| [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) | **연결 전에 꼭 읽을 것.** 남은 문제와 고친 결함 |
| [docs/LLM_REPORT.md](docs/LLM_REPORT.md) | 보고서·발표용 측정 결과 |
| [CHANGELOG.md](CHANGELOG.md) | 버전별 변경 기록 |
| [docs/eval/](docs/eval/) | 버전별 평가 원본 기록 |

## API

| 주소 | 하는 일 |
|---|---|
| `POST /internal/review-hunk` | PR 헝크 검토 (GitHub Action용). PR 전체 예산 최대 45초 |
| `POST /internal/judge` | 경고 1건 판정 (웹 서버용, 형식 A → 형식 B). 건당 30초 |
| `POST /internal/fix` | 수정안 생성 (12월 범위, 임시) |
| `GET /internal/health` | 모델 준비 여부 |

모든 요청에 `X-Internal-Key` 헤더가 필요하다. 형식은 [docs/TEAM_API.md](docs/TEAM_API.md)에 있다.

## 처리 순서

```text
경고 (형식 A) + 파일 전체
  -> 함수 추출 (ContextExtractor, C는 CFunctionFinder)
  -> 상수 판정 (ConstantArgs): Java CWE-89·78·22·79에서 값이 상수뿐이면 LLM 없이 오탐 추정
  -> LLM 판정 (VerdictService, 여러 건은 VerdictBatch로 심각도 순)
  -> 남은 시간으로 설명 -> 수정 방향 (FixService)
```

| 클래스 | 하는 일 |
|---|---|
| `LlmServer` | HTTP 서버. 주소별로 아래 서비스를 부름 |
| `HunkReviewService` | 헝크 검토. 예산 안에서 판정·설명·수정 방향 |
| `JudgeService`, `FixApiService` | `/internal/judge`, `/internal/fix` |
| `OllamaClient`, `OpenAiCompatibleClient` | LLM 호출. 외부 API의 사용 한도(429)는 기다렸다 다시 보냄 |
| `StructuredLlm` | JSON 스키마 강제, 파싱, 재요청 |
| `QaService` | 질의응답 (Java 호출만, API 없음) |

프롬프트는 `src/main/resources/prompts/*.txt`에 있다.

## 처음 실행

1. JDK 17을 설치한다. `JAVA_HOME`은 JDK 17을 가리켜야 한다.
2. LLM을 하나 고른다.
   - **외부 API (기본, GPU 없어도 됨):** 아래 "무료 외부 API(Groq)로 실행"
   - **로컬 Ollama (선택):** [Ollama](https://ollama.com) 설치 후 `ollama pull qwen2.5-coder:7b` (4.7GB, RAM 8GB 이상 권장)
3. 테스트를 돌린다. 첫 실행은 Maven과 라이브러리를 내려받으므로 인터넷이 필요하다.

```bash
./mvnw test
```

Ubuntu에서는 `sudo apt install openjdk-17-jdk`로 JDK를 설치한다. 실행 권한이 없으면 `chmod +x mvnw`를 먼저 실행한다.

## 서버 실행

### 무료 외부 API(Groq)로 실행

1. https://console.groq.com 에 가입하고 https://console.groq.com/keys 에서 키를 만든다. 결제 수단은 넣지 않아도 된다. 무료 한도를 넘으면 요금 대신 429 오류가 난다.
2. 아래 변수를 설정하고 서버를 실행한다 (PowerShell). 주소와 모델은 기본값이 Groq와 `openai/gpt-oss-120b`라서 키만 넣으면 된다.

```powershell
$env:SR_INTERNAL_KEY = '비밀값'
$env:SR_LLM_API_KEY = '발급받은 키'
./mvnw -q compile exec:java "-Dexec.mainClass=secureview.llm.LlmServer"
```

3. 판정 요청을 보내 확인한다. 1~2초 안에 `TRUE_POSITIVE`가 나오면 정상이다.

```powershell
curl.exe -H "X-Internal-Key: 비밀값" -H "Content-Type: application/json" --data-binary "@examples/judge-request.json" http://127.0.0.1:8081/internal/judge
```

- GitHub Actions에서는 키를 저장소 Secrets에 `LLM_API_KEY`로 넣고 `SR_LLM_API_KEY: ${{ secrets.LLM_API_KEY }}`로 넘긴다.
- 키를 넣으면 검사할 코드가 그 API 업체로 전송된다.
- 다른 OpenAI 형식 API(OpenAI, GitHub Models 등)도 `SR_LLM_BASE_URL`, `SR_LLM_MODEL`, `SR_LLM_API_KEY`만 바꾸면 된다. 실제로 확인한 것은 Groq뿐이다.
- 예전처럼 `SR_LLM_PROVIDER=openai`를 넣어도 같게 동작한다.

**무료 한도 (Groq `openai/gpt-oss-120b`, 2026-11 기준):** 분당 30회·8천 토큰, 하루 1천 회·20만 토큰.

- 경고 1건 판정에 약 2천 토큰, 경고 5건 PR 한 번에 약 9천~1만 3천 토큰을 쓴다.
- 분당 한도에 걸리면 알려 준 시간만큼 기다렸다 다시 보낸다. 1분 넘게 기다려야 하면(하루 한도 등) 그 경고는 `UNDECIDED`이고, 응답의 `rateLimited`가 `true`가 된다.
- 무료 서비스는 모델이 없어질 수 있다(`llama-3.3-70b-versatile`은 이미 없다). `404 model_not_found`가 나면 `curl.exe -H "Authorization: Bearer 키" https://api.groq.com/openai/v1/models`로 목록을 보고 `SR_LLM_MODEL`을 바꾼다.

### OpenAI API로 실행 (유료)

코드는 고치지 않는다. 값 3개만 바꾸면 Groq 대신 OpenAI를 부른다. OpenAI는 결제 수단이 필요하고 쓴 만큼 요금이 나간다.

| 값 | 넣을 내용 |
|---|---|
| `SR_LLM_API_KEY` | OpenAI 키 |
| `SR_LLM_BASE_URL` | `https://api.openai.com/v1` |
| `SR_LLM_MODEL` | OpenAI 모델 이름 (예: `gpt-4.1-mini`). Groq처럼 앞에 `openai/`를 붙이지 않는다 |

- **GitHub Actions:** 저장소 Settings → Secrets and variables → Actions에서 Secrets에 `LLM_API_KEY`, Variables에 `SR_LLM_BASE_URL`, `SR_LLM_MODEL`을 넣는다. 두 Variables를 비우면 무료 Groq `openai/gpt-oss-120b`를 쓴다.
- **직접 실행 (PowerShell):** 위 "무료 외부 API(Groq)로 실행"과 같고, 변수만 아래처럼 넣는다.

```powershell
$env:SR_LLM_API_KEY = 'OpenAI 키'
$env:SR_LLM_BASE_URL = 'https://api.openai.com/v1'
$env:SR_LLM_MODEL = 'gpt-4.1-mini'
```

- 요청에 `temperature: 0.1`과 JSON 스키마 형식을 넣으므로, 둘 다 받는 일반 채팅 모델을 고른다. 추론형 모델은 `temperature`를 바꾸면 400 오류가 날 수 있다.
- OpenAI로 실제 PR을 돌려 본 적은 아직 없다. 처음 쓸 때 판정 요청을 한 번 보내 확인한다.

### 로컬 Ollama로 실행

```powershell
$env:SR_INTERNAL_KEY = '비밀값'
$env:SR_LLM_PROVIDER = 'ollama'
./mvnw -q compile exec:java "-Dexec.mainClass=secureview.llm.LlmServer"
```

Ollama `/v1`(OpenAI 형식)으로 부를 때는 `SR_LLM_PROVIDER`를 비우고 `SR_LLM_BASE_URL='http://localhost:11434/v1'`, `SR_LLM_MODEL='qwen2.5-coder:7b'`로 두고 `SR_LLM_API_KEY`는 비운다. 이때는 Ollama를 켜기 전에 아래를 설정한다. 그대로 두면 긴 함수가 잘리고, 5분 쉬면 모델이 내려가 다음 판정이 30초 제한에 걸린다.

```powershell
$env:OLLAMA_CONTEXT_LENGTH = '8192'
$env:OLLAMA_KEEP_ALIVE = '24h'
ollama serve
```

GitHub 러너(ubuntu-latest)에서 판정 1건: Groq `openai/gpt-oss-120b` 1~2초, Ollama 7B 72초(30초 제한 초과). PR 검토에는 외부 API를 쓴다.

## 측정 도구

```bash
./mvnw -q compile exec:java "-Dexec.mainClass=secureview.llm.Eval" "-Dexec.args=examples/SqlCases.java 89 1"
```

```bash
./mvnw -q compile exec:java "-Dexec.mainClass=secureview.llm.SpeedBench" "-Dexec.args=examples/Large500.java 89 10 40"
```

- `Eval`: 예제 파일의 판정 정확도. `SpeedBench`: 500줄 파일 처리 시간.
- 외부 API 측정은 `src/test/java/secureview/llm/ApiBench.java` 첫 주석에 사용법이 있다. OWASP Benchmark 표본과 500줄 PR 검토를 잰다.

## 실행할 때 주의

- `./mvnw` 명령은 PowerShell과 Bash에서 같다. `-D` 옵션은 전체를 따옴표로 감싸야 한다. 따옴표가 없으면 PowerShell이 옵션을 잘라 `Unknown lifecycle phase` 오류가 난다.
- Windows PowerShell에서 한글이 깨지면 먼저 아래 두 줄을 실행한다.

```powershell
chcp 65001
$env:MAVEN_OPTS = '-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8'
```

# llm-server (LLM 서버) — 유환민

Ollama + qwen2.5-coder:7b로 경고 1건을 판정해서 **형식 B**를 돌려주는 서버.

- 만들 API: `POST /internal/judge`, `GET /internal/health` (`docs/api.md` "모듈 간 통신")
- 입력: 형식 A 1건 + `sourceCode`(파일 전체) / 출력: 형식 B
- Ollama 호출 시 `format`에 JSON 스키마를 넣어 출력 형식 강제
- 업로드 코드는 구분자로 감싸 **데이터로만** 넘기기 (프롬프트 인젝션 방지)
- 판정 값은 `TRUE_POSITIVE` / `LIKELY_FALSE_POSITIVE` / `UNDECIDED` 세 가지만. 그 외는 버리고 `UNDECIDED`
- Ollama 포트(11434)는 이 PC 안에서만 열어둔다

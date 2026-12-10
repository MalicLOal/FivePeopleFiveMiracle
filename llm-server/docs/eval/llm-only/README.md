# LLM 단독 vs SecuReview 비교 실험

멘토링 피드백(2026-12-11): "요즘 LLM은 취약점을 잘 찾는데 정적 분석을 왜 쓰냐"에 답하기 위해, 같은 코드를 두 방식으로 판정해 비교한다.

| 방식 | 하는 일 |
|---|---|
| LLM 단독 | 정적 분석 없이 파일 전체를 주고 "취약점을 모두 찾아라". 그 분류의 CWE를 보고하면 "잡음" |
| SecuReview | Semgrep 경고(PR 검토와 같은 규칙·버전) → 상수 판정(LLM 없음) → LLM 판정. 진짜 또는 판정 못 함이 남으면 "잡음" |

- 표본: OWASP Benchmark 1.2에서 SQL·명령어·경로·XSS 분류마다 진짜 63 + 안전 63, 총 504건 (`sample-504.csv`). Semgrep 경고가 없는 테스트도 넣었다. 정적 분석이 놓친 진짜도 비교에 들어가게 하기 위해서다.
- 모델·클라이언트·온도는 두 방식이 같다 (저장소 변수 `SR_LLM_MODEL`, 비우면 Groq `openai/gpt-oss-120b`).
- 실행: `bench/llm-only` 브랜치에 push하면 Actions(`bench-llm-only.yml`)가 돌고 `results.jsonl`, `results.md`, `semgrep-time.txt`를 이 폴더에 커밋한다. 무료 하루 한도에 걸리면 멈추고, 다음 push 때 이어서 잰다.
- 코드: `src/test/java/secureview/llm/LlmOnlyBench.java`, `CompareSummary.java`
- 로컬 확인(키 없이 상수 판정까지): `-Dexec.args="BenchmarkJava폴더 docs/eval/llm-only/sample-504.csv x.jsonl 1 static"`

## 주의

- Benchmark는 공개 데이터라 모델이 학습 때 봤을 수 있다. 두 방식 모두 같은 조건이다.
- LLM 단독이 줄 번호를 틀려도 분류(CWE)가 맞으면 맞은 것으로 쳤다. LLM 단독에 유리한 기준이다.

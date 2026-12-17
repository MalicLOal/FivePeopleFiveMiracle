## 상수 판정 단계 확인 (LLM 없이, OWASP Benchmark 표본 504건 전체)

2026-12-17 실행. `LlmOnlyBench`를 `static` 모드로 돌려 "Semgrep 경고 → 상수 판정"까지만 쟀다. API 키가 필요 없고, 504건을 모두 쟀다.

| 분류 | 진짜 중 Semgrep 경고 | 안전 중 Semgrep 경고 | 경고 중 상수로 걸러진 진짜 | 경고 중 상수로 걸러진 안전 |
|---|---|---|---|---|
| sqli | 45/63 | 43/63 | 0/45 | 30/43 |
| cmdi | 63/63 | 63/63 | 0/63 | 10/63 |
| pathtraver | 58/63 | 58/63 | 0/58 | 46/58 |
| xss | 29/63 | 18/63 | 0/29 | 10/18 |
| 전체 | 195/252 (77.4%) | 182/252 | **0/195 (0%)** | **96/182 (52.7%)** |

- 상수 판정은 Semgrep이 경고한 진짜 취약점 195건 중 하나도 지우지 않았다.
- 같은 단계가 안전한 코드에 붙은 경고 182건 중 96건(52.7%)을 LLM을 부르기 전에 걸러 냈다. 그만큼 LLM 호출과 오탐이 줄어든다.
- 놓친 진짜 57건(22.6%)은 처음부터 Semgrep 경고가 없던 것이다. 특히 XSS(29/63)와 SQL(45/63)의 규칙 범위가 좁다.

재현: `./mvnw -q test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=secureview.llm.LlmOnlyBench -Dexec.args="BenchmarkJava폴더 docs/eval/llm-only/sample-504.csv x.jsonl 30 static"`

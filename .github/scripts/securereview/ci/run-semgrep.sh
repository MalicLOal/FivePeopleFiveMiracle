#!/usr/bin/env bash
# PR에서 바뀐 Java 파일만 Semgrep으로 검사해서 SARIF 파일을 만든다. (컴파일이 필요 없다)
#
# 사용법: run-semgrep.sh <규칙 파일 또는 Semgrep 설정> <결과 SARIF 경로>
# 필요한 환경변수: GH_TOKEN, PR_NUMBER, GITHUB_REPOSITORY (GitHub Actions가 넣어 준다)
# 작업 폴더: checkout한 저장소 맨 위 (SARIF 안의 경로가 저장소 기준 상대 경로가 되도록)
set -euo pipefail

CONFIG="$1"
OUT="$2"
SEMGREP_VERSION="${SEMGREP_VERSION:-1.188.0}"

# 결과가 없을 때도 Action이 "정적 분석 결과 없음"과 "경고 0건"을 구분할 수 있게 빈 SARIF를 먼저 만든다
empty_sarif() {
  printf '%s\n' '{"version":"2.1.0","runs":[{"tool":{"driver":{"name":"Semgrep OSS","rules":[]}},"results":[]}]}' > "$OUT"
}

# 1. 바뀐 파일 목록 (삭제된 파일은 빼고 .java만)
# gh pr diff --name-only는 한글 이름을 "\355\232..."로 바꿔서 .java로 알아보지 못한다. API는 원래 이름을 준다
mapfile -t CHANGED < <(gh api "repos/$GITHUB_REPOSITORY/pulls/$PR_NUMBER/files?per_page=100" --paginate --jq '.[].filename' | grep -E '\.java$' || true)
FILES=()
for f in "${CHANGED[@]}"; do
  [ -f "$f" ] && FILES+=("$f")
done

if [ "${#FILES[@]}" -eq 0 ]; then
  echo "바뀐 Java 파일이 없어요. 정적 분석을 건너뜁니다."
  empty_sarif
  exit 0
fi
echo "정적 분석 대상 Java 파일 ${#FILES[@]}개"

# 2. Semgrep 설치 (GitHub 러너에는 pipx가 들어 있다)
if ! command -v semgrep >/dev/null 2>&1; then
  pipx install --quiet "semgrep==${SEMGREP_VERSION}" >/dev/null
fi
semgrep --version

# 3. 검사. 경고가 있어도 실패로 치지 않는다(--error 없음). 판정은 LLM 서버가 한다
semgrep scan --config "$CONFIG" --metrics=off --quiet --sarif --output "$OUT" "${FILES[@]}"

COUNT=$(python3 -c "import json,sys; d=json.load(open(sys.argv[1])); print(sum(len(r.get('results',[])) for r in d.get('runs',[])))" "$OUT")
echo "Semgrep 경고 ${COUNT}건 → $OUT"

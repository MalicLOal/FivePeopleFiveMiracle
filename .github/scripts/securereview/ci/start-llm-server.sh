#!/usr/bin/env bash
# GitHub Action 러너 안에서 LLM 서버를 잠깐 켠다. 팀 서버나 GPU 없이, 외부 AI API(OpenAI 형식, 기본 Groq)를 부른다.
#
# 사용법: start-llm-server.sh <llm-server 폴더>
# 필요한 환경변수:
#   SR_LLM_API_KEY   외부 AI API 키 (저장소 Secrets의 LLM_API_KEY)
#   SR_LLM_BASE_URL  기본 https://api.groq.com/openai/v1
#   SR_LLM_MODEL     기본 openai/gpt-oss-120b
# 하는 일:
#   1) 이번 실행에서만 쓰는 내부 키를 새로 만들어 SR_INTERNAL_KEY로 다음 단계에 넘긴다 (로그에는 가려진다)
#   2) 127.0.0.1:8081에 서버를 켜고, /internal/health가 UP이 될 때까지 기다린다
#   3) 다음 단계에 SR_LLM_URL을 넘긴다
set -euo pipefail

SERVER_DIR="$1"
PORT="${SR_LLM_PORT:-8081}"
LOG="${RUNNER_TEMP:-/tmp}/llm-server.log"
WAIT_SEC="${SR_LLM_WAIT_SEC:-240}"

if [ -z "${SR_LLM_API_KEY:-}" ]; then
  echo "SR_LLM_API_KEY가 비어 있어요. 저장소 Settings → Secrets and variables → Actions에 LLM_API_KEY를 넣어 주세요."
  exit 1
fi

INTERNAL_KEY="$(openssl rand -hex 24)"
echo "::add-mask::${INTERNAL_KEY}"

export SR_INTERNAL_KEY="$INTERNAL_KEY"
export SR_LLM_PROVIDER=openai
export SR_LLM_BASE_URL="${SR_LLM_BASE_URL:-https://api.groq.com/openai/v1}"
export SR_LLM_MODEL="${SR_LLM_MODEL:-openai/gpt-oss-120b}"
export SR_LLM_HOST=127.0.0.1
export SR_LLM_PORT="$PORT"
export MAVEN_OPTS="${MAVEN_OPTS:-} -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"

cd "$SERVER_DIR"
# 빌드 결과(target/classes)와 부품 jar(target/dependency)가 캐시에서 되살아났으면 Maven을 띄우지 않는다
if [ -f target/classes/secureview/llm/LlmServer.class ] && [ -d target/dependency ]; then
  echo "LLM 서버 빌드 캐시 사용 (모델: ${SR_LLM_MODEL})"
else
  chmod +x mvnw
  echo "LLM 서버 빌드 중 (모델: ${SR_LLM_MODEL})"
  ./mvnw -q -B compile dependency:copy-dependencies -DincludeScope=runtime
fi

# 다음 단계가 끝날 때까지 살아 있도록 백그라운드로 켠다. 작업(job)이 끝나면 GitHub가 정리한다
nohup java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 \
  -cp "target/classes:target/dependency/*" secureview.llm.LlmServer > "$LOG" 2>&1 &
echo "LLM 서버 시작 (PID $!), 로그: $LOG"

URL="http://127.0.0.1:${PORT}"
for ((i = 0; i < WAIT_SEC; i += 3)); do
  if curl -fsS -H "X-Internal-Key: ${INTERNAL_KEY}" "${URL}/internal/health" >/dev/null 2>&1; then
    echo "LLM 서버 준비 완료 (${i}초)"
    {
      echo "SR_LLM_URL=${URL}"
      echo "SR_INTERNAL_KEY=${INTERNAL_KEY}"
    } >> "$GITHUB_ENV"
    exit 0
  fi
  sleep 3
done

echo "::error::LLM 서버가 ${WAIT_SEC}초 안에 준비되지 않았어요. API 키나 모델 이름(SR_LLM_MODEL)을 확인해 주세요."
echo "----- LLM 서버 로그 (마지막 40줄) -----"
tail -n 40 "$LOG" || true
exit 1

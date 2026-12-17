# 비교 실험(LLM 단독 vs SecuReview)을 GitHub Actions 없이 내 노트북에서 이어서 재는 스크립트
# GPU 필요 없음. LLM은 Groq 서버가 돌리고, 노트북은 문제를 보내고 답만 받는다.
# 이미 잰 테스트는 건너뛰므로 몇 번을 다시 실행해도 이어서 잰다.
#
# 실행 (PowerShell, 저장소의 llm-server 폴더에서):
#   powershell -ExecutionPolicy Bypass -File .\docs\eval\llm-only\run-laptop.ps1            # Qwen (기본)
#   powershell -ExecutionPolicy Bypass -File .\docs\eval\llm-only\run-laptop.ps1 -Model gpt # GPT
# 멈추려면 Ctrl+C. 그때까지 잰 결과는 파일에 남는다.

param(
    [ValidateSet("qwen", "gpt")]
    [string]$Model = "qwen",   # 기본은 Qwen: PR 검토(GPT)와 하루 한도를 나눠 쓰지 않으려고
    [int]$Hours = 72           # 이 시간 동안 돌다가 멈춘다 (한도에 걸리면 알아서 기다림)
)

$ErrorActionPreference = "Stop"   # 오류가 나면 바로 멈춤
chcp 65001 > $null                # 콘솔 한글 깨짐 방지
[Console]::OutputEncoding = [Text.Encoding]::UTF8

# 1. 위치 잡기: 이 파일은 llm-server\docs\eval\llm-only 안에 있으므로 세 단계 위가 llm-server
$LlmServer = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
Set-Location $LlmServer

# 2. 모델과 결과 파일 이름 정하기 (Actions와 같은 파일에 이어서 쓴다)
if ($Model -eq "gpt") { $ModelName = "openai/gpt-oss-120b"; $Out = "results" }
else                  { $ModelName = "qwen/qwen3.8-27b";    $Out = "results-qwen" }
$OutFile = "docs/eval/llm-only/$Out.jsonl"

# 3. 필요한 프로그램 확인
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw "Java 17이 없어요. https://adoptium.net 에서 Temurin 17을 설치해 주세요." }
if (-not (Get-Command git  -ErrorAction SilentlyContinue)) { throw "Git이 없어요. https://git-scm.com 에서 설치해 주세요." }

# 4. OWASP Benchmark 받기 (처음 한 번만, 공백 없는 경로에 둔다)
$Bench = "C:\SR\BenchmarkJava"
if (-not (Test-Path $Bench)) {
    New-Item -ItemType Directory -Force -Path "C:\SR" > $null
    git clone --depth 1 https://github.com/OWASP-Benchmark/BenchmarkJava $Bench
}

# 5. Groq API 키: 화면에 보이지 않게 입력받는다 (파일에 저장하지 않음)
if (-not $env:SR_LLM_API_KEY) {
    $secure = Read-Host "Groq API 키를 붙여 넣고 Enter (화면에 안 보여요)" -AsSecureString
    $env:SR_LLM_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
}
$env:SR_LLM_MODEL = $ModelName
$env:JAVA_TOOL_OPTIONS = "-Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8"

# 6. 실험하는 동안만 노트북이 절전 모드로 들어가지 않게 한다 (끝나면 원래대로)
Add-Type -Namespace Sr -Name Power -MemberDefinition '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint f);'
[Sr.Power]::SetThreadExecutionState([uint32]"0x80000001") > $null   # 계속 깨어 있기

try {
    $before = if (Test-Path $OutFile) { (Get-Content $OutFile).Count } else { 0 }
    Write-Host "모델 $ModelName, 이미 잰 것 $before / 504건. 시작해요. (노트북 덮개를 닫지 마세요)"
    $minutes = $Hours * 60
    # 7. 실험 실행: 한도에 걸리면 기다렸다 이어서 잰다
    & .\mvnw.cmd -q test-compile exec:java "-Dexec.classpathScope=test" "-Dexec.mainClass=secureview.llm.LlmOnlyBench" "-Dexec.args=$Bench docs/eval/llm-only/sample-504.csv $OutFile $minutes"
}
finally {
    [Sr.Power]::SetThreadExecutionState([uint32]"0x80000000") > $null  # 절전 설정 원래대로
    $after = if (Test-Path $OutFile) { (Get-Content $OutFile).Count } else { 0 }
    Write-Host ""
    Write-Host "끝. $before 건 → $after 건 (504건 중)"
    Write-Host "결과를 팀 저장소에 올리려면:"
    Write-Host "  git add docs/eval/llm-only/$Out.jsonl docs/eval/llm-only/$Out.md"
    Write-Host "  git commit -m `"bench: 노트북에서 이어서 잰 결과 $Out [skip ci]`""
    Write-Host "  git push origin bench/llm-only"
}

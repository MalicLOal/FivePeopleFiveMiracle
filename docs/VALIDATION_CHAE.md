# 채무진 — 독립 재검증 모듈
기존 파일 수정 없음. Java 17 API 기준. 실제 분석기와 PR 게시 흐름은 아직 연결하지 않음.

- SuggestionValidator: CodeFix 임시 적용, Java 구문 검사, 독립 분석기 전후 경고 비교. 분석기 미연결 시 실패.
- AdoptionMetrics: 경고 해결률 계산 (실제 suggestion 채택률과 다름).
- WarningSnapshot: PR/파일 범위와 커밋별 경고 저장, 불러오기, 다음 결과 비교. 호출자가 동일 분석 설정과 실제 후속 커밋임을 보장해야 함. 저장 파일은 신뢰할 수 있는 위치에 보관. 기존 파일 덮어쓰기 금지.
- ValidationSmoke: 모의 분석기 기반 독립 테스트.

## PowerShell 테스트 (저장소 루트, JDK 17 이상)
```powershell
cd .github/scripts/securereview
$out = Join-Path $env:TEMP ([guid]::NewGuid().ToString())
New-Item -ItemType Directory $out | Out-Null
javac --release 17 -encoding UTF-8 -d $out src/main/java/secureview/action/review/CodeFix.java (Get-ChildItem src/main/java/secureview/action/validation/*.java).FullName validation-smoke/ValidationSmoke.java
if ($LASTEXITCODE -eq 0) { java -cp $out ValidationSmoke }
```
## 추후 팀 합의 필요
ReviewRunner에서 suggestion 게시 전에 validate 호출, 성공한 경우만 게시. Analyzer는 완전한 독립 분석 결과와 안정적인 경고 식별자를 반환해야 함. 실패/시간초과/불완전 결과는 예외 처리. WarningSnapshot은 검증 후 실제 게시된 경고만 저장하고 다음 PR 커밋의 완전한 분석 결과와 비교. Actions 실행 간 저장소 및 권한은 팀과 합의. 기존 action.yml 및 팀원 코드는 수정하지 않음. 구문 검사는 전체 컴파일이 아님. 실제 분석기 및 PR 자동 실행 미검증.

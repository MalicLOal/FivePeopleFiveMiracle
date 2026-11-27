# Hunk 단위 GitHub Code Review 재설계안

## 1. 목표

GitHub Pull Request의 변경된 코드만 Hunk 단위로 검토하는 GitHub Action을 만든다.
각 Hunk는 독립된 리뷰 입력으로 변환하고, 결과가 확정된 경우에만 해당 줄에 인라인 댓글을 게시한다.

**이 GitHub Action 기반 PR 리뷰가 프로젝트의 메인 방향이다.**
웹에 코드를 올려 검사하던 기존 방식(`backend`, `frontend`)은 메인에서 빠졌고,
계속 쓸지, 결과 보기용으로만 남길지, 정리할지는 팀 논의 중이다.
결정 전까지는 기존 웹 코드를 지우거나 고치지 않고, PR 리뷰 경로를 별도로 만든다.

## 2. 범위

### 포함

- `pull_request` 이벤트 수신
- 대상 저장소의 Diff와 변경된 파일 목록 수신
- Unified Diff를 Hunk로 분해
- Hunk별 컨텍스트와 전체 파일 소스 구성
- 정적 분석 또는 LLM을 통한 취약점 검토
- PR 인라인 리뷰 댓글 게시
- 실패와 오탐을 구분한 요약 댓글
- 재실행 시 중복 댓글 방지

### 제외

- PR 머지 차단 정책
- 프라이빗 저장소 외부 배포
- 자동 코드 수정 커밋
- 기존 업로드 분석 화면의 데이터 구조 교체
- 전체 저장소의 독립 전수 분석

## 3. 현재 구조와 역할

| 모듈 | 기존 역할 | Hunk 리뷰에서의 역할 |
|---|---|---|
| `backend` | 업로드 분석 작업과 결과 저장 | 변경하지 않거나, 향후 재사용 가능한 내부 클라이언트만 추가 |
| `analysis-server` | Java 소스 컴파일과 SpotBugs/FindSecBugs 분석 | 변경된 Java 파일을 분석하거나 정적 경고 후보를 제공 |
| `llm-server` | 경고 하나의 판정과 설명 생성 | Hunk 전용 검토 API와 결과 스키마 제공 |
| GitHub Action | 아직 없음 | PR 데이터 수집, Hunk 분해, 분석 호출, 댓글 게시 조정 |

Hunk 리뷰의 기본 실행 주체는 별도 GitHub Action/JAR 또는 스크립트로 둔다.
기존 `backend`을 PR 실행 경로의 중간 서버로 재사용하지 않는다.

이유는 다음과 같다.

- PR 이벤트와 GitHub 토큰은 코드 호스팅 계층에서 처리하는 것이 적절하다.
- 업로드 분석은 작업 큐와 화면 결과 저장을 담당하고, PR 리뷰는 요청당 짧은 일회성 작업이다.
- 두 실행 경계를 분리하면 기존 `secureview.pipeline=mock/real` 동작에 영향을 주지 않는다.
- 후속 단계에서 백엔드가 필요한 경우에만 공통 분석 코드를 호출할 수 있다.

## 4. 실행 구조

```text
Pull Request 이벤트
  -> GitHub Action
  -> GitHub Diff/API에서 변경 파일과 Hunk 수집
  -> 지원 언어의 변경 줄 필터링
  -> Hunk 컨텍스트와 전체 파일 구성
  -> Analysis 서버 또는 로컬 정적 분석
  -> LLM 서버 Hunk 검토 API
  -> 결과 검증과 줄 매핑
  -> GitHub Pull Request Review 댓글 게시
```

### 권장 워크플로

`.github/workflows/securereview.yml`은 다음 조건에서 실행한다.

- `pull_request`
- `opened`
- `synchronize`
- `reopened`
- `ready_for_review`

포크 PR에는 기본 제공 `GITHUB_TOKEN`이 쓰기 권한이 제한될 수 있으므로,
댓글 게시 실패는 치명적 오류로 숨기지 않고 요약 로그와 스텝 실패를 분리한다.

## 5. Hunk 추출 규칙

### Hunk 식별자

각 Hunk에 다음 식별자를 부여한다.

```text
sha256(filePath + "\n" + hunkHeader + "\n" + hunkPatch)
```

식별자는 재실행 시 중복 댓글 제거와 로그 추적에 사용한다.

### 포함 대상

- 추가된 줄
- 수정 전후의 제거와 추가가 포함된 Hunk
- Diff 상 주석이 아닌 실행 코드가 있는 줄
- 이진 파일이 아닌 텍스트 파일

### 제외 대상

- 삭제 전용 Hunk
- 파일 헤더와 메타데이터
- 주석만 변경된 Hunk
- 설정 파일과 생성 파일
- 1회 요청당 설정된 최대 파일 크기와 바이트 크기를 초과한 Hunk

초기 구현은 Java에 제한한다.
다른 언어는 분석 서버와 프롬프트가 준비된 뒤 확장한다.

### 컨텍스트

Hunk에 다음 값을 포함한다.

| 필드 | 설명 |
|---|---|
| `filePath` | 저장소 상대 경로 |
| `baseSha` | 비교 기준 커밋 |
| `headSha` | PR head 커밋 |
| `hunkHeader` | 원본 Unified Diff의 위치 헤더 |
| `oldStartLine` | 변경 전 시작 줄 |
| `oldLineCount` | 변경 전 줄 수 |
| `newStartLine` | 변경 후 시작 줄 |
| `newLineCount` | 변경 후 줄 수 |
| `addedLines` | 이 Hunk에 추가된 줄과 신규 줄 번호 |
| `patch` | Unified Diff Hunk 본문 |
| `sourceCode` | 새 파일 전체 또는 신뢰 가능한 크기 내 소스 |
| `contextLines` | Hunk 앞뒤의 컨텍스트 줄 |

전체 소스 대신 컨텍스트만 보내는 방식은 프롬프트 인젝션과 누락을 줄이지 못할 수 있으므로,
초기에는 전체 소스와 Hunk를 분리해서 전송한다.
단, 전체 소스는 최대 크기를 강제하고 프롬프트 구분자로 데이터로만 전달한다.

## 6. Hunk 검토 API

기존 `/internal/judge`는 경고 기반 단건 판정이다.
Hunk 검토 전용으로 다음 API를 추가한다.

- `POST /internal/review-hunk`
- `GET /internal/health`

기존 `/internal/judge`는 업로드 분석 화면과 호환성을 위해 유지한다.

### 요청

```json
{
  "reviewId": "PR head SHA 또는 고유 실행 식별자",
  "hunk": {
    "id": "Hunk 식별자",
    "filePath": "src/main/java/example/UserDao.java",
    "language": "java",
    "baseSha": "기준 커밋",
    "headSha": "PR head 커밋",
    "newStartLine": 16,
    "newLineCount": 12,
    "patch": "@@ -15,3 +16,12 @@",
    "addedLines": [
      {"line": 16, "code": "String sql = ..."},
      {"line": 17, "code": "statement.executeQuery(sql);"}
    ]
  },
  "sourceCode": "전체 파일 내용"
}
```

### 응답

```json
{
  "hunkId": "Hunk 식별자",
  "findings": [
    {
      "id": "hunkId:CWE-89:42",
      "cwe": "CWE-89",
      "severity": "HIGH",
      "line": 42,
      "endLine": 42,
      "title": "SQL 삽입 가능성",
      "verdict": "TRUE_POSITIVE",
      "confidence": 0.91,
      "explanation": "외부 입력이 PreparedStatement로 바인딩되지 않고 SQL에 연결됩니다.",
      "evidenceLines": [38, 42],
      "suggestion": "쿼리 문자열과 입력값을 분리하고 ? 자리에 바인딩하세요.",
      "fix": {
        "startLine": 41,
        "endLine": 42,
        "code": "        PreparedStatement ps = conn.prepareStatement(\"SELECT * FROM users WHERE name = ?\");\n        ps.setString(1, name);\n        ResultSet rs = ps.executeQuery();"
      },
      "model": "qwen2.5-coder:7b",
      "latencySec": 8.2
    }
  ]
}
```

#### 필드 규칙 (Action 쪽에서 기대하는 것)

| 필드 | 규칙 |
|---|---|
| `id` | 같은 Hunk의 같은 결과는 재실행해도 **같은 값**. 중복 댓글 방지에 쓴다 |
| `line`, `endLine` | head 기준 새 파일 줄 번호. `endLine`이 없으면 `line`과 같다고 본다 |
| `explanation`, `suggestion` | 읽는 사람은 **초급 개발자**. 해요체, 쉬운 말, 전문 용어는 풀어서, 공격 예시 한 개 정도 |
| `fix` | 바로 반영할 수 있는 고친 코드. head 파일의 `startLine`~`endLine` 줄을 `code`로 바꾼다는 뜻. 들여쓰기까지 포함, 여러 줄은 `\n`. 만들 수 없으면 `null` |
| 응답 시간 | Hunk 하나에 **85초 안**. 넘으면 Action이 그 Hunk를 "검토 실패"로 요약에 남긴다 |
| 오류 | `{"error": "...", "message": "..."}` + 4xx/5xx. `message`는 PR 요약 댓글에 보일 수 있으니 소스나 키를 넣지 않는다 |

`fix`가 Hunk의 첫 추가 줄 ~ 마지막 추가 줄 범위 안에 있고 그 범위가 30줄 이하이면,
Action은 GitHub `suggestion` 블록(Commit suggestion 버튼)으로 보여 준다. 범위를 벗어나면 diff만 보여 준다.

허용 판정은 기존 형식과 맞춘다.

- `TRUE_POSITIVE`
- `LIKELY_FALSE_POSITIVE`
- `UNDECIDED`

다만 Hunk 리뷰에서는 `LIKELY_FALSE_POSITIVE`와 `UNDECIDED`는 기본적으로 인라인 댓글을 게시하지 않는다.
실패와 정상 무검출을 요약 로그로 구분한다.

## 7. 댓글 게시 규칙

GitHub API의 Pull Request Review 코멘트는 head 커밋과 신규 파일의 줄 번호가 필요하다.

```text
pulls/{number}/reviews
{
  "commit_id": headSha,
  "event": "COMMENT",
  "comments": [
    {
      "path": "src/main/java/example/UserDao.java",
      "line": 42,
      "side": "RIGHT",
      "body": "..."
    }
  ]
}
```

### 게시 조건

- `verdict == TRUE_POSITIVE`
- `line`이 해당 PR에서 추가되었거나 수정된 줄
- 파일이 현재 head 커밋에 존재
- 동일 `findingId` 또는 같은 위치와 내용을 가진 기존 봇 댓글이 없음

줄이 Hunk에 포함되지 않으면 개별 댓글을 만들지 않고 요약 댓글에만 기록한다.
이 경우 근거가 추가 변경으로 인해 취약하지만 정확한 댓글 위치를 찾을 수 없다고 표시한다.

### 댓글 본문

댓글에는 다음 내용을 제한적으로 포함한다.

- CWE 또는 취약점 종류
- 확신도
- 근거가 된 코드 동작
- 구체적인 수정 방향
- 이슈가 확실하지 않을 때 확인 요청 문구

소스 전체를 노출하지 않고, 프롬프트 응답을 그대로 게시하지 않는다.

## 8. 중복과 멱등성

GitHub 댓글의 봇 식별자와 `findingId`를 한 번에 관리한다.

- 재실행 전에 작성한 봇 댓글을 조회한다.
- 봇 본문 마지막에 정규식으로 추출 가능한 `<!-- securereview-id: ... -->`를 둔다.
- 같은 head SHA와 finding ID가 있으면 중복 게시하지 않는다.
- head SHA가 바뀌면 이전 댓글을 삭제하거나 해결하지 않는다.
- 새 SHA의 결과만 다시 게시하고 요약한다.

중복 댓글 삭제는 권한과 사용자 혼동 위험이 있어 초기 버전에는 구현하지 않는다.

## 9. 보안 요구사항

- 모든 내부 API는 `X-Internal-Key`로 인증한다.
- GitHub 토큰은 저장소 시크릿에만 둔다.
- 로그에 토큰, 내부 키, 전체 소스를 남기지 않는다.
- 소스와 PR 데이터는 프롬프트 텍스트와 분리한다.
- 요청 본문 크기를 제한한다.
- 외부에서 온 PR 코드에 프롬프트 지시가 포함될 수 있음을 전제로 한다.
- PR 작성자의 설정을 임의로 실행하거나 빌드 스크립트를 실행하지 않는다.
- 최초 검토는 샌드박스 또는 격리된 실행 환경에서 Java 컴파일과 정적 분석을 수행한다.

## 10. 구현 단계

### Phase 1. Hunk 추출기

담당 후보: GitHub Action 구현 담당

- GitHub PR Diff 수집
- Unified Diff 파서
- 변경 줄과 파일별 매핑
- 크기 제한과 제외 규칙
- 단위 테스트

완료 기준:

- 각 Hunk의 신규 줄 번호가 정확하다.
- 삭제 전용과 중복 Hunk가 필터링된다.
- 동일 입력에 대해 동일한 Hunk ID가 생성된다.

### Phase 2. LLM Hunk API

담당 후보: 유환민

- `/internal/review-hunk` 추가
- 요청과 응답 DTO 추가
- Hunk 전용 프롬프트와 JSON 스키마 추가
- 전체 소스를 구분자로 감싸는 기존 보안 패턴 적용
- `/internal/judge`와의 호환성 유지

완료 기준:

- 잘못된 요청은 400으로 거절된다.
- 응답은 스키마 검증을 통과한다.
- line 번호가 Hunk 범위 밖이면 `INVALID_LINE`으로 거절된다.
- `TRUE_POSITIVE` 결과에는 가능한 한 `fix`가 들어 있고, 설명은 초급 개발자용 해요체다.
- Hunk 하나를 85초 안에 처리한다.

Action 쪽 호출 코드는 준비되어 있다: `.github/scripts/securereview/.../review/LlmServerReviewer.java` (PR #7).

### Phase 3. 정적 분석 연동

담당 후보: 정성훈, 김회승

- 변경된 Java 파일만 분석하는 진입점 분리
- SpotBugsFinding을 Hunk Finding으로 변환
- LLM 호출 전 후보 건수 제한
- 컴파일 실패와 분석 실패 분리

완료 기준:

- 변경 Hunk와 일치하지 않는 정적 분석 결과는 제외된다.
- 컴파일 실패를 정상 무검출로 저장하지 않는다.

### Phase 4. GitHub 댓글 게시

담당 후보: 민재 또는 별도 Action 담당

- GitHub API 호출
- 인라인 위치 검증
- 요약 결과 게시
- 멱등성 검사
- 토큰 권한 문서화

완료 기준:

- 인라인 줄을 찾지 못한 결과가 요약에 남는다.
- 같은 실행을 재실행해도 중복 인라인 댓글이 없다.
- 포크 PR 권한 부족을 명확한 로그로 알린다.

### Phase 5. 동작 검증

- 정상 취약점 Hunk fixture
- 오탐 fixture
- 삭제 전용 Hunk fixture
- 여러 Hunk fixture
- Hunk 밖 근거 fixture
- 프롬프트 지시문이 포함된 소스 fixture
- 재실행 중복 게시 fixture

성능 기준은 구현 후 별도 측정한다.
초기 제한은 한 실행당 Hunk 20개, 파일 20개, 요청당 소스 1MB로 둔다.

## 11. 권장 패키지 구조

GitHub Action 전용 코드는 초기에는 별도 폴더에 둔다.

```text
.github/workflows/securereview.yml
.github/scripts/
  securereview/
    src/
      main/java/.../
```

형식이 커지면 별도 Gradle 또는 Node 프로젝트로 분리한다.
현재 팀 작업을 고려하면 Java와 기존 모듈을 재사용하려면 Gradle 프로젝트가 적합하다.

LLM 서버는 다음 클래스를 추가한다.

```text
llm-server/src/main/java/secureview/llm/
  HunkReviewRequest.java
  HunkReviewResponse.java
  HunkReviewService.java
  HunkReviewFinding.java
```

프롬프트와 스키마는 다음 경로에 둔다.

```text
llm-server/src/main/resources/prompts/
  hunk-review.txt
  hunk-review.schema.json
```

## 12. 구현 착수 순서

1. PR head/base SHA와 변경 파일 수집
2. Unified Diff Hunk 추출기와 줄 매핑 테스트
3. LLM Hunk API와 스키마
4. 정적 분석 후보와 Hunk 매칭
5. 인라인 댓글과 요약 댓글 게시
6. 멱등성, 권한, 크기 제한 검증
7. 실제 저장소의 샘플 PR로 수동 검증

이 순서로 진행하면 기존 웹 화면과 업로드 분석을 건드리지 않은 채
GitHub Action을 독립적으로 완성할 수 있다.

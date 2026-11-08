# FivePeopleFiveMiracle. — SecuReview

컴퓨터를 좋아하는 모든 사람을 위한 사이트의 1단계, **SecuReview(코드 보안 검사)**.
Java 코드를 올리면 정적 분석(SpotBugs + FindSecBugs)으로 의심 지점을 찾고,
팀 서버의 LLM(Ollama + Qwen2.5-Coder)이 진짜 취약점인지 판정해서 쉬운 설명을 보여준다.

## 폴더 구조와 담당

| 폴더 | 내용 | 담당 |
| --- | --- | --- |
| `backend/` | 웹 서버 (Spring Boot 4.1, Java 17) | 강민재, 정성훈(업로드·작업 큐) |
| `frontend/` | 화면 (Vue 3) | 강민재 |
| `analysis-server/` | 분석 서버 (S1~S3) | 정성훈, 김회승 |
| `llm-server/` | LLM 서버 (S4~S5) | 유환민 |
| `verify/` | 재검증 모듈 (S7, 12월) | 채무진 |
| `docs/` | API 명세 링크, 코드 위치 안내 | 전체 |

API 명세: `docs/README.md`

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

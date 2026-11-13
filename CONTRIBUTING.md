# 팀 작업 안내 (Git 처음이어도 따라 하기)

이 저장소는 팀 5명이 같은 코드 원본을 함께 쓰는 곳입니다.
**main = 팀 공용 최종본**이고, 각자 **브랜치**에서 작업한 뒤 **PR(Pull Request)** 로 확인받고 합칩니다.

```
① 최신 받기 → ② 내 브랜치 → ③ 작업·커밋 → ④ 올리기 → ⑤ PR → ⑥ 확인 후 합치기
```

---

## 0. 처음 한 번만

1. GitHub에서 온 **저장소 초대**를 수락합니다 (메일 또는 github.com 오른쪽 위 알림).
2. 필요한 프로그램: Git, JDK 17, IntelliJ IDEA (화면 작업이면 Node.js도). 버전은 `README.md` 참고.
3. 내 컴퓨터로 받기 (clone)
   - IntelliJ 시작 화면 → **저장소 복제(Get from VCS)**
   - URL: `https://github.com/MalicLOal/FivePeopleFiveMiracle.git`
   - 처음 한 번 GitHub 로그인 창이 뜨면 로그인합니다 (비공개 저장소라 필요).
   - **디렉터리 이름 끝에 점(.)이 없는지** 확인 (Windows는 점으로 끝나는 폴더를 못 만듦)
4. 커밋에 내 이름이 찍히도록 설정 (PowerShell)
   ```powershell
   git config --global user.name "홍길동"
   git config --global user.email "GitHub에 등록한 이메일"
   ```

---

## 1. 매일 작업하는 순서

### ① 최신 코드 받기 (Pull)
작업을 시작하기 전에 **항상** 먼저 합니다.
- IntelliJ: 위쪽 메뉴 **Git → 프로젝트 업데이트(Update Project)** → Merge 선택 → 확인
- 명령어: `git checkout main` → `git pull`

### ② 내 브랜치 만들기 (Branch)
main에서 바로 작업하지 않습니다.
- IntelliJ: 왼쪽 아래(또는 위쪽) 브랜치 이름 클릭 → **새 브랜치(New Branch)**
- 명령어: `git checkout -b 이름/할일`

**브랜치 이름 규칙**: `이름/할일` (영어 소문자, 하이픈)

| 예 | 뜻 |
| --- | --- |
| `seonghun/analysis-server` | 성훈: 분석 서버 |
| `hwanmin/llm-judge` | 환민: LLM 판정 |
| `mujin/verify-docker` | 무진: 재검증 Docker |
| `minjae/frontend-login` | 민재: 로그인 화면 |

### ③ 작업하고 커밋하기 (Commit)
작은 단위로 자주 커밋합니다. 하루 작업을 한 번에 몰아서 커밋하지 않기.
- IntelliJ: **Git → 커밋(Commit)** (`Ctrl+K`) → 바뀐 파일 체크 → 메시지 쓰기 → 커밋
- 명령어: `git add .` → `git commit -m "메시지"`

**커밋 메시지 규칙**: `폴더: 무엇을 했는지`

```
analysis-server: /internal/analyze에서 SpotBugs 실행
llm-server: 판정 JSON 스키마 강제 추가
backend: 업로드 파일 크기 검사 수정
```

### ④ GitHub에 올리기 (Push)
- IntelliJ: **Git → 푸시(Push)** (`Ctrl+Shift+K`)
- 명령어: `git push -u origin 내브랜치이름` (두 번째부터는 `git push`)

### ⑤ PR 만들기 (Pull Request)
1. GitHub 저장소에 들어가면 노란 줄에 **Compare & pull request** 버튼이 뜹니다. 클릭.
2. 제목: 무엇을 했는지 한 줄
3. 본문에 아래 세 가지를 씁니다.
   - **무엇을 바꿨나**
   - **어떻게 확인했나** (실행해 봤다, 테스트 통과 등)
   - **봐줬으면 하는 부분**
4. 오른쪽 **Reviewers**에 확인해 줄 사람을 지정 → **Create pull request**

### ⑥ 확인받고 합치기 (Review → Merge)
- 리뷰어는 **Files changed** 탭에서 코드를 보고, 줄마다 댓글을 달 수 있습니다.
- 문제없으면 **Approve**, 고칠 게 있으면 **Request changes**.
- 고칠 게 있으면 같은 브랜치에서 고치고 다시 Push하면 PR에 자동으로 추가됩니다.
- 확인이 끝나면 **Merge pull request** → **Confirm merge**.
- 합친 뒤에는 ① 으로 돌아가 main을 다시 받고, 다음 작업은 새 브랜치에서 시작합니다.

**누가 리뷰하나**

| 바꾼 곳 | 리뷰어 |
| --- | --- |
| 내 폴더 안에서만 | 팀장(민재) 또는 아무나 한 명 |
| 웹 서버 ↔ 분석 서버가 만나는 부분 | 민재 + 성훈 |
| 웹 서버 ↔ LLM 서버가 만나는 부분 | 민재 + 환민 |
| API 모양(요청·응답 필드) | 해당 담당자 모두 + 명세 문서 먼저 수정 |

---

## 2. 꼭 지킬 것

1. **main에 바로 Push하지 않기.** 항상 브랜치 → PR.
2. **작업 시작 전에 항상 Pull.** 오래된 코드 위에서 작업하면 충돌이 커집니다.
3. **자기 폴더 위주로 작업.** 남의 폴더를 고쳐야 하면 먼저 그 사람에게 말하기.
4. **API 모양을 바꾸려면 명세 문서부터.** `docs/README.md`의 명세 링크 → 수정 → 팀 채팅 공지 → 코드 PR.
5. **비밀값은 절대 커밋하지 않기.** 비밀번호, API 키, `X-Internal-Key` 값 등은 환경변수로. 실수로 올렸으면 바로 팀장에게 알리기 (키를 바꿔야 함).
6. **안 돌아가는 코드를 main에 합치지 않기.** 최소한 실행은 해보고 PR 올리기. 웹 서버를 고쳤으면 `cd backend` → `.\gradlew.bat test`.

---

## 3. 막혔을 때

- **반나절 이상** 막히면 팀장에게, **하루가 넘으면** 교수님께 문의.
- GitHub **Issues**에 `질문` 라벨을 달아 기록해 두면 다른 사람도 같은 문제를 찾아볼 수 있습니다.

### 충돌(conflict)이 났을 때
두 사람이 같은 파일의 같은 줄을 다르게 고치면 Git이 어느 쪽을 쓸지 물어봅니다.
1. IntelliJ가 **충돌 해결(Merge Conflicts)** 창을 띄웁니다.
2. 파일을 열면 왼쪽(내 것) / 가운데(결과) / 오른쪽(남의 것)이 나란히 보입니다.
3. 화살표를 눌러 남길 쪽을 고르거나 가운데를 직접 고친 뒤 **적용(Apply)**.
4. 무엇을 남겨야 할지 모르겠으면 **그 코드를 쓴 사람과 같이** 봅니다. 혼자 지우지 않기.

### 자주 하는 실수
| 상황 | 해결 |
| --- | --- |
| main에서 작업해 버렸다 (아직 커밋 전) | 브랜치를 새로 만들면 바뀐 내용이 그대로 따라옵니다. 그 브랜치에서 커밋 |
| Push가 거절됐다 (rejected) | 먼저 Pull해서 최신 내용을 받은 뒤 다시 Push |
| 커밋 메시지를 잘못 썼다 (Push 전) | IntelliJ 커밋 기록에서 오른쪽 클릭 → 커밋 메시지 편집 |
| 뭔가 꼬였다 | 아무것도 지우지 말고 화면을 캡처해서 팀 채팅에 올리기 |

---

## 4. 할 일 관리 (Issues)

- 할 일 하나 = 이슈 하나. 예: `분석 서버 /internal/analyze 만들기`
- 오른쪽 **Assignees**에 담당자, **Labels**에 종류 지정

| 라벨 | 뜻 |
| --- | --- |
| `질문` | 막혀서 도움이 필요함 |
| `버그` | 동작이 이상함 |
| `데모` | 11/13 데모에 꼭 필요 |
| `12월` | 데모 이후 작업 |

- PR 본문에 `closes #이슈번호`를 쓰면 PR이 합쳐질 때 이슈가 자동으로 닫힙니다.

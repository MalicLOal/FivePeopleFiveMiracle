package secureview.action;

import java.util.List;
import java.util.Map;

/**
 * 초급 개발자를 위한 취약점별 학습 안내. 인라인 댓글의 "용어 풀이"와 요약 댓글 끝의
 * "공부하면 좋은 것", "앞으로 이렇게 해 보세요"에 쓴다.
 *
 * <p>검토기(LLM) 응답과 상관없이 늘 같은 내용이 나오도록 Action 안에 고정해 두었다.
 * 새 취약점 종류를 다루게 되면 여기에 항목을 추가한다.
 */
public final class LearningGuide {

    public record Link(String title, String url) {
    }

    /**
     * @param name    쉬운 이름
     * @param concept 한두 문장 개념 설명 (댓글의 용어 풀이)
     * @param study   공부할 것
     * @param links   참고 자료
     * @param habit   앞으로 들이면 좋은 습관 한 줄
     */
    public record Topic(String name, String concept, List<String> study, List<Link> links, String habit) {
    }

    private static final Map<String, Topic> TOPICS = Map.of(
            "CWE-89", new Topic(
                    "SQL 삽입 (SQL Injection)",
                    "사용자가 보낸 값이 SQL 문장의 일부로 해석되어, 개발자가 의도하지 않은 SQL이 실행되는 문제예요.",
                    List.of(
                            "`PreparedStatement`와 `?` 자리 표시자(바인딩)를 쓰는 방법",
                            "`Statement`와 `PreparedStatement`의 차이",
                            "JPA, MyBatis 같은 도구를 쓸 때도 문자열을 이어 붙이면 똑같이 위험하다는 점 (`#{}`와 `${}`의 차이 등)"),
                    List.of(
                            new Link("OWASP SQL Injection Prevention Cheat Sheet",
                                    "https://cheatsheetseries.owasp.org/cheatsheets/SQL_Injection_Prevention_Cheat_Sheet.html"),
                            new Link("CWE-89", "https://cwe.mitre.org/data/definitions/89.html")),
                    "SQL을 만들 때는 문자열을 `+`로 잇지 말고, 처음부터 `PreparedStatement`와 `?`로 쓰는 습관을 들여 보세요."),
            "CWE-78", new Topic(
                    "OS 명령 삽입 (OS Command Injection)",
                    "사용자가 보낸 값이 운영체제 명령의 일부가 되어, 다른 명령이나 옵션이 함께 실행되는 문제예요.",
                    List.of(
                            "`Runtime.exec(String)` 대신 `ProcessBuilder`에 인자를 하나씩 넘기는 방법",
                            "입력값 검사에서 허용 목록(allowlist)이 금지 목록보다 안전한 이유",
                            "외부 명령을 꼭 실행해야 하는지, Java 라이브러리로 대신할 수 있는지 (예: 압축은 `java.util.zip`)"),
                    List.of(
                            new Link("OWASP OS Command Injection Defense Cheat Sheet",
                                    "https://cheatsheetseries.owasp.org/cheatsheets/OS_Command_Injection_Defense_Cheat_Sheet.html"),
                            new Link("CWE-78", "https://cwe.mitre.org/data/definitions/78.html")),
                    "외부 명령을 실행하기 전에 \"Java 라이브러리로 할 수 없을까?\"를 먼저 생각해 보세요. 꼭 실행해야 하면 인자를 나눠서 넘기세요."),
            "CWE-798", new Topic(
                    "코드에 적힌 비밀값 (Hard-coded Credentials)",
                    "비밀번호나 API 키를 코드에 직접 적으면, 저장소를 볼 수 있는 사람 누구나 그 값을 알게 되는 문제예요.",
                    List.of(
                            "환경변수와 `System.getenv()`로 설정값을 읽는 방법",
                            "GitHub Secrets, `.env` 파일과 `.gitignore`의 역할",
                            "비밀값을 실수로 커밋했을 때 해야 할 일 (값 바꾸기가 먼저예요)"),
                    List.of(
                            new Link("OWASP Secrets Management Cheat Sheet",
                                    "https://cheatsheetseries.owasp.org/cheatsheets/Secrets_Management_Cheat_Sheet.html"),
                            new Link("CWE-798", "https://cwe.mitre.org/data/definitions/798.html")),
                    "비밀번호, 키, 토큰은 처음부터 코드 밖(환경변수, Secrets)에 두는 습관을 들여 보세요."),
            "CWE-79", new Topic(
                    "크로스 사이트 스크립팅 (XSS)",
                    "사용자가 보낸 값이 웹 페이지에 그대로 들어가서, 다른 사람의 브라우저에서 스크립트로 실행되는 문제예요.",
                    List.of(
                            "출력할 때 HTML 이스케이프하기 (템플릿 엔진의 기본 이스케이프)",
                            "`innerHTML`과 `textContent`의 차이",
                            "Content Security Policy(CSP)의 역할"),
                    List.of(
                            new Link("OWASP XSS Prevention Cheat Sheet",
                                    "https://cheatsheetseries.owasp.org/cheatsheets/Cross_Site_Scripting_Prevention_Cheat_Sheet.html"),
                            new Link("CWE-79", "https://cwe.mitre.org/data/definitions/79.html")),
                    "사용자가 보낸 값을 화면에 보여 줄 때는 항상 이스케이프되는지 확인하세요."),
            "CWE-22", new Topic(
                    "경로 조작 (Path Traversal)",
                    "사용자가 보낸 파일 이름에 `../` 같은 값이 들어가서, 원래 열면 안 되는 파일을 읽거나 쓰게 되는 문제예요.",
                    List.of(
                            "`Path.normalize()`와 `startsWith()`로 기준 폴더 밖을 막는 방법",
                            "사용자가 보낸 이름 대신 서버가 만든 ID로 파일을 저장하는 방법"),
                    List.of(
                            new Link("OWASP Path Traversal", "https://owasp.org/www-community/attacks/Path_Traversal"),
                            new Link("CWE-22", "https://cwe.mitre.org/data/definitions/22.html")),
                    "파일 경로에 사용자가 보낸 값을 쓸 때는 기준 폴더 밖으로 나가지 않는지 꼭 검사하세요."));

    private static final Topic UNKNOWN = new Topic(
            "보안 취약점",
            "외부에서 들어온 값을 충분히 검사하지 않고 쓰면 여러 종류의 보안 문제가 생길 수 있어요.",
            List.of("OWASP Top 10에서 자주 나오는 취약점 종류 훑어보기"),
            List.of(new Link("OWASP Top 10", "https://owasp.org/www-project-top-ten/")),
            "바깥에서 들어온 값은 항상 의심하고, 쓰기 전에 검사하는 습관을 들여 보세요.");

    /** 취약점 종류와 상관없이 초급 개발자에게 도움이 되는 조언 */
    public static final List<String> GENERAL_ADVICE = List.of(
            "요청 파라미터, 파일 이름, 폼 입력처럼 **바깥에서 들어오는 값은 항상 의심**하고, 쓰기 전에 검사하세요.",
            "PR은 **작게 나눠** 올려 보세요. 사람 리뷰도 쉬워지고, SecuReview도 더 정확하게 볼 수 있어요.",
            "자동 검토가 \"문제없음\"이라고 해도 100% 안전하다는 뜻은 아니에요. 궁금한 점은 팀원에게 물어보세요.");

    private LearningGuide() {
    }

    public static Topic topic(String cwe) {
        return cwe == null ? UNKNOWN : TOPICS.getOrDefault(cwe, UNKNOWN);
    }

    public static boolean known(String cwe) {
        return cwe != null && TOPICS.containsKey(cwe);
    }
}

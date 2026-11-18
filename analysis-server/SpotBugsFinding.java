SpotBugsFinding.java
역할: 발견된 취약점 하나의 정보를 저장하는 클래스


public class SpotBugsFinding {

    // FindSecBugs에서 탐지한 취약점 규칙 이름
    private final String bugType;

    // 취약점의 CWE 번호
    private final String cwe;

    // 취약점에 대한 상세 설명
    private final String message;

    // 취약점이 발견된 Java 파일 이름
    private final String fileName;

    // 취약점이 시작되는 소스 코드 줄 번호
    private final int startLine;

    // 취약점이 끝나는 소스 코드 줄 번호
    private final int endLine;

    // 취약점이 발견된 Java 클래스 이름
    private final String className;

    // 취약점의 우선순위
    private final String priority;

    // 생성자: 분석된 취약점 정보를 전달받아 저장
    public SpotBugsFinding(
            String bugType,
            String cwe,
            String message,
            String fileName,
            int startLine,
            int endLine,
            String className,
            String priority) {

        this.bugType = bugType;
        this.cwe = cwe;
        this.message = message;
        this.fileName = fileName;
        this.startLine = startLine;
        this.endLine = endLine;
        this.className = className;
        this.priority = priority;
    }

    // 취약점 규칙 이름 반환
    public String getBugType() {
        return bugType;
    }

    // CWE 번호 반환
    public String getCwe() {
        return cwe;
    }

    // 취약점 설명 반환
    public String getMessage() {
        return message;
    }

    // 파일 이름 반환
    public String getFileName() {
        return fileName;
    }

    // 시작 줄 번호 반환
    public int getStartLine() {
        return startLine;
    }

    // 끝 줄 번호 반환
    public int getEndLine() {
        return endLine;
    }

    // 클래스 이름 반환
    public String getClassName() {
        return className;
    }

    // 우선순위 반환
    public String getPriority() {
        return priority;
    }
}

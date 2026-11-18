SpotBugsResult.java
역할: SpotBugs 정적 분석 전체 결과를 저장하는 클래스


import java.nio.file.Path;
import java.util.List;

public class SpotBugsResult {

    // SpotBugs 분석 실행 성공 여부
    private final boolean success;

    // 분석 결과가 저장된 XML 파일 경로
    private final Path reportFile;

    // SpotBugs 실행 과정에서 발생한 로그
    private final String executionLog;

    // 분석 과정에서 발견된 취약점 목록
    private final List<SpotBugsFinding> findings;

    // 생성자: 전체 분석 결과를 전달받아 저장
    public SpotBugsResult(
            boolean success,
            Path reportFile,
            String executionLog,
            List<SpotBugsFinding> findings) {

        this.success = success;
        this.reportFile = reportFile;
        this.executionLog = executionLog;
        this.findings = findings;
    }

    // 분석 성공 여부 반환
    public boolean isSuccess() {
        return success;
    }

    // XML 보고서 경로 반환
    public Path getReportFile() {
        return reportFile;
    }

    // 실행 로그 반환
    public String getExecutionLog() {
        return executionLog;
    }

    // 발견된 취약점 목록 반환
    public List<SpotBugsFinding> getFindings() {
        return findings;
    }
}

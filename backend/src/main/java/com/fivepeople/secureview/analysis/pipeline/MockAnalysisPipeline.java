package com.fivepeople.secureview.analysis.pipeline;

import com.fivepeople.secureview.analysis.Analysis;
import com.fivepeople.secureview.analysis.Finding;
import com.fivepeople.secureview.analysis.Severity;
import com.fivepeople.secureview.analysis.Stage;
import com.fivepeople.secureview.analysis.Verdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 가짜 파이프라인 (테스트·화면 개발용).
 * 진짜 분석 서버와 LLM 서버 없이도 업로드 → 진행 → 결과 화면을 끝까지 돌려볼 수 있게
 * 단계를 흉내 내고, 파일에서 SQL을 문자열로 이어 붙인 줄을 찾아 가짜 경고를 만든다.
 *
 * secureview.pipeline=mock 일 때만 켜진다 (기본값).
 * 결과 설명에는 항상 "[가짜 판정]"이 붙어서 진짜 결과와 헷갈리지 않는다.
 */
@Component
@ConditionalOnProperty(name = "secureview.pipeline", havingValue = "mock", matchIfMissing = true)
public class MockAnalysisPipeline implements AnalysisPipeline {

    private static final Logger log = LoggerFactory.getLogger(MockAnalysisPipeline.class);

    /** "SELECT ... " + 변수  처럼 SQL 문자열에 무언가를 이어 붙이는 줄 */
    private static final Pattern SQL_CONCAT = Pattern.compile(
            "(?i)\"\\s*(select|insert|update|delete)\\b[^\"]*\"\\s*\\+|\\+\\s*\"[^\"]*\\b(where|and|or|values)\\b");
    private static final Pattern METHOD_SIGNATURE = Pattern.compile(
            "^\\s*(public|private|protected|static|\\s)+[\\w<>\\[\\],\\s]+\\s+(\\w+)\\s*\\([^;]*$");

    private final AnalysisProgressService progress;
    private final TaskExecutor executor;
    private final long delayMs;

    public MockAnalysisPipeline(AnalysisProgressService progress, TaskExecutor executor,
                                @Value("${secureview.mock.delay-ms:700}") long delayMs) {
        this.progress = progress;
        this.executor = executor;
        this.delayMs = delayMs;
    }

    @Override
    public void start(UUID jobId) {
        executor.execute(() -> run(jobId)); // 업로드 응답은 바로 보내고, 분석은 뒤에서 진행
    }

    private void run(UUID jobId) {
        try {
            step(jobId, Stage.S1, 15);
            step(jobId, Stage.S2, 35);
            Analysis analysis = progress.get(jobId);
            List<String> lines = readLines(Path.of(analysis.getStoredPath()));
            step(jobId, Stage.S3, 45);
            step(jobId, Stage.S4, 55);

            for (int i = 0; i < lines.size(); i++) {
                if (SQL_CONCAT.matcher(lines.get(i)).find()) {
                    step(jobId, Stage.S5, 75);
                    progress.saveFinding(fakeFinding(jobId, lines, i + 1));
                }
            }
            step(jobId, Stage.S5, 95);
            progress.complete(jobId);
        } catch (Exception e) {
            log.warn("가짜 파이프라인 실패 jobId={}", jobId, e);
            progress.fail(jobId, "분석 중 오류가 발생했습니다.");
        }
    }

    private Finding fakeFinding(UUID jobId, List<String> lines, int line) {
        Finding f = new Finding(jobId, "CWE-89", "SQL 인젝션", Severity.HIGH,
                "FindSecBugs", "SQL_INJECTION_JDBC",
                "This use of java/sql/Statement can be vulnerable to SQL injection", line);

        // 경고 줄에서 위로 올라가며 메서드 시작 줄을 찾고, 중괄호 짝으로 끝 줄을 찾는다
        int start = line;
        String name = "unknown";
        for (int i = line - 1; i >= 0; i--) {
            var m = METHOD_SIGNATURE.matcher(lines.get(i));
            if (m.find()) { start = i + 1; name = m.group(2); break; }
        }
        int end = findBlockEnd(lines, start);
        f.setFunction(name, start, end, String.join("\n", lines.subList(start - 1, end)));

        f.setJudgement(Verdict.TRUE_POSITIVE, List.of(line),
                "[가짜 판정] " + line + "번 줄에서 외부 입력이 문자열 연결로 SQL에 들어갑니다. "
                        + "공격자가 따옴표를 넣으면 쿼리의 의미가 바뀔 수 있습니다. "
                        + "PreparedStatement와 ? 자리 표시자를 사용하세요.",
                "id = \"' OR '1'='1\"", "mock");
        return f;
    }

    private static int findBlockEnd(List<String> lines, int startLine) {
        int depth = 0;
        boolean opened = false;
        for (int i = startLine - 1; i < lines.size(); i++) {
            for (char c : lines.get(i).toCharArray()) {
                if (c == '{') { depth++; opened = true; }
                if (c == '}') depth--;
            }
            if (opened && depth <= 0) return i + 1;
        }
        return lines.size();
    }

    private void step(UUID jobId, Stage stage, int percent) throws InterruptedException {
        progress.moveTo(jobId, stage, percent);
        if (delayMs > 0) Thread.sleep(delayMs);
    }

    private static List<String> readLines(Path path) throws IOException {
        try {
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (java.nio.charset.MalformedInputException e) {
            return Files.readAllLines(path, StandardCharsets.ISO_8859_1);
        }
    }
}

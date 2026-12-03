package secureview.action.analysis;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import secureview.action.diff.Hunk;

/**
 * 이번 실행에서 읽은 정적 분석 경고 전체. Hunk마다 "그 Hunk에서 추가된 줄에 걸린 경고"만 꺼내 준다
 * (LLM 서버 TEAM_API: findings는 바뀐 줄에 걸린 경고).
 *
 * @param available 정적 분석 결과를 실제로 읽었는지. false면 {@link #problem()}에 이유가 있다
 */
public record StaticFindings(boolean available, List<StaticFinding> all, List<String> tools, int withoutCwe,
                             String problem) {

    public StaticFindings {
        all = List.copyOf(all);
        tools = List.copyOf(tools);
    }

    /** 정적 분석을 쓰지 않는 실행 (가짜 검토기, 데모) */
    public static StaticFindings none() {
        return new StaticFindings(false, List.of(), List.of(), 0, null);
    }

    public static StaticFindings failed(String problem) {
        return new StaticFindings(false, List.of(), List.of(), 0, problem);
    }

    /**
     * SARIF 파일 여러 개(쉼표로 구분)를 읽어 합친다. 파일이 없거나 깨졌으면 {@link #failed(String)}.
     *
     * @param sarifPaths 예: "semgrep.sarif" 또는 "semgrep.sarif,codeql.sarif"
     */
    public static StaticFindings load(String sarifPaths, Path workspace) {
        if (sarifPaths == null || sarifPaths.isBlank()) {
            return failed("정적 분석 결과 파일(SR_SARIF)이 지정되지 않았어요");
        }
        SarifReader reader = new SarifReader(workspace);
        Map<String, StaticFinding> byId = new LinkedHashMap<>();
        Set<String> tools = new LinkedHashSet<>();
        int withoutCwe = 0;
        for (String raw : sarifPaths.split(",")) {
            String p = raw.trim();
            if (p.isEmpty()) {
                continue;
            }
            Path file = Path.of(p);
            if (!Files.isRegularFile(file)) {
                return failed("정적 분석 결과 파일을 찾지 못했어요: " + p + " (정적 분석 단계가 실패했을 수 있어요)");
            }
            try {
                SarifReader.Result r = reader.read(file);
                r.findings().forEach(f -> byId.putIfAbsent(f.findingId(), f));
                tools.addAll(r.tools());
                withoutCwe += r.withoutCwe();
            } catch (IOException | RuntimeException e) {
                return failed("정적 분석 결과 파일을 읽지 못했어요: " + p + " (" + e.getClass().getSimpleName() + ")");
            }
        }
        return new StaticFindings(true, new ArrayList<>(byId.values()), new ArrayList<>(tools), withoutCwe, null);
    }

    /** 이 Hunk에서 추가된 줄에 걸린 경고. 줄 순서대로 */
    public List<StaticFinding> forHunk(Hunk hunk) {
        List<StaticFinding> out = new ArrayList<>();
        for (StaticFinding f : all) {
            if (f.path().equals(hunk.filePath()) && hunk.isAddedLine(f.line())) {
                out.add(f);
            }
        }
        out.sort((a, b) -> Integer.compare(a.line(), b.line()));
        return out;
    }
}

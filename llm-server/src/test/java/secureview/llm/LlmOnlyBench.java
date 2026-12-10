package secureview.llm;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 멘토링 피드백(12/11) "LLM에 코드만 맡긴 리뷰와 비교" 실험.
 * 같은 OWASP Benchmark 테스트를 두 방식으로 판정해 jsonl에 한 줄씩 남긴다.
 *
 * <ul>
 *   <li>tool: 우리 도구. Semgrep 경고(표본 CSV에 미리 적어 둠) → 상수 판정 → LLM 판정(ApiBench.judge, PR 검토와 같은 순서).
 *       경고가 없으면 LLM을 부르지 않고 "안 잡음". 경고가 하나라도 남으면(진짜 또는 판정 못 함) "잡음".</li>
 *   <li>llm: LLM 단독. 정적 분석 없이 파일 전체를 주고 "취약점을 모두 찾아라". 그 분류의 CWE를 보고하면 "잡음".</li>
 * </ul>
 * 모델·클라이언트·온도는 두 방식이 같다. 무료 한도에 걸리면 기다렸다 이어서 재고, 다시 실행하면 잰 테스트는 건너뛴다.
 *
 * 사용: ./mvnw -q test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=secureview.llm.LlmOnlyBench
 *       -Dexec.args="BenchmarkJava폴더 docs/eval/llm-only/sample-504.csv 결과.jsonl 제한분 [static]"
 *       마지막에 static을 주면 LLM 없이 상수 판정까지만 계산한다(키 없이 확인용).
 */
public final class LlmOnlyBench {

    /** 같은 취약점을 가리키는 CWE 번호. LLM이 상위·하위 CWE로 답해도 맞은 것으로 본다. */
    static final Map<Integer, Set<Integer>> SAME_CWE = Map.of(
            89, Set.of(89, 564, 943),
            78, Set.of(78, 77, 88),
            22, Set.of(22, 23, 36, 73),
            79, Set.of(79, 80, 83, 87));

    static final String SCHEMA = """
            {"type":"object","properties":{"findings":{"type":"array","items":{"type":"object","properties":{
            "cwe":{"type":"integer"},"line":{"type":"integer"},"reason":{"type":"string"}},
            "required":["cwe","line","reason"]}}},"required":["findings"]}""";

    static final String PROMPT = """
            너는 보안 코드 리뷰어다. 아래 Java 파일에서 보안 취약점을 모두 찾아라.
            취약점마다 CWE 번호, 위험한 호출이 있는 줄 번호(코드 앞 숫자), 이유 한 문장(한국어)을 적는다.
            확실하지 않은 것은 넣지 않는다. 취약점이 없으면 findings를 빈 목록으로 둔다.

            [코드] 각 줄 앞의 숫자는 라인 번호다.
            <<<CODE
            %s
            CODE>>>

            아래 JSON 형식으로만 답하라.
            {"findings": [{"cwe": 89, "line": 57, "reason": "이유"}]}""";

    public static void main(String[] args) throws Exception {
        Path benchDir = Path.of(args[0]);
        Path sampleCsv = Path.of(args[1]);
        Path out = Path.of(args[2]);
        int minutes = Integer.parseInt(args[3]);
        boolean staticOnly = args.length > 4 && args[4].equals("static");
        boolean renamed = args.length > 4 && args[4].equals("rename");   // 이름을 바꾼 코드로 (모델이 Benchmark를 외웠는지 확인)
        int limit = args.length > 5 ? Integer.parseInt(args[5]) : Integer.MAX_VALUE; // 표본 앞에서부터 이만큼만
        Path code = benchDir.resolve("src/main/java/org/owasp/benchmark/testcode");
        List<ApiBench.Sample> samples = readSample(sampleCsv);
        if (samples.size() > limit) {
            samples = samples.subList(0, limit);
        }

        if (staticOnly) {
            System.out.println(staticSummary(samples, code));
            return;
        }

        OpenAiCompatibleClient client = new OpenAiCompatibleClient(
                envOr("SR_LLM_BASE_URL", OpenAiCompatibleClient.DEFAULT_BASE_URL), System.getenv("SR_LLM_API_KEY"),
                envOr("SR_LLM_MODEL", OpenAiCompatibleClient.DEFAULT_MODEL), Duration.ofMinutes(2));
        long deadline = System.currentTimeMillis() + minutes * 60_000L;
        ApiBench.WaitOnLimit llm = new ApiBench.WaitOnLimit(client, deadline);
        VerdictBatch batch = new VerdictBatch(new VerdictService(llm));
        ContextExtractor extractor = new ContextExtractor();
        JsonNode schema = StructuredLlm.MAPPER.readTree(SCHEMA);

        Files.createDirectories(out.toAbsolutePath().getParent());
        Set<String> done = new HashSet<>();
        for (JsonNode r : ApiBench.read(out)) {
            done.add(r.path("test").asText());
        }
        System.out.printf("표본 %d건, 이미 잰 것 %d건, 제한 %d분, 모델 %s%n", samples.size(), done.size(), minutes, client.model());

        int measured = 0;
        for (ApiBench.Sample s : samples) {
            if (done.contains(s.test())) {
                continue;
            }
            if (System.currentTimeMillis() > deadline) {
                System.out.println("제한 시간이 지나 멈춤. 다음 실행에서 이어서 잰다.");
                break;
            }
            String source = Files.readString(code.resolve(s.test() + ".java"));
            if (renamed) {
                source = rename(source, s.test());
            }
            Map<String, Object> record = new LinkedHashMap<>();
            try {
                record.put("test", s.test());
                record.put("category", s.category());
                record.put("cwe", ApiBench.CATEGORIES.get(s.category()));
                record.put("real", s.real());
                record.put("model", client.model());
                record.put("renamed", renamed);
                record.put("tool", toolJudge(s, source, batch, extractor, client, llm));
                record.put("llm", llmOnly(s, source, schema, client, llm));
            } catch (ApiBench.Stop e) {
                System.out.println("멈춤: " + e.getMessage());
                break;
            } catch (LlmException e) {
                if (e.getCause() instanceof ApiBench.Stop stop) {
                    System.out.println("멈춤: " + stop.getMessage());
                    break;
                }
                throw e;
            }
            Files.writeString(out, StructuredLlm.MAPPER.writeValueAsString(record) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            measured++;
            @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) record.get("tool");
            @SuppressWarnings("unchecked") Map<String, Object> l = (Map<String, Object>) record.get("llm");
            System.out.printf("%d/%d %s %s %s | 도구 %s %s초 | LLM 단독 %s %s초 %s토큰%n", done.size() + measured, samples.size(),
                    s.test(), s.category(), s.real() ? "진짜" : "안전", t.get("flagged"), t.get("sec"), l.get("flagged"),
                    l.get("sec"), l.get("tokens"));
        }
        String summary = CompareSummary.summary(ApiBench.read(out), samples.size());
        System.out.println(summary);
        Files.writeString(Path.of(out.toString().replaceAll("\\.jsonl$", "") + ".md"), summary, StandardCharsets.UTF_8);
    }

    /** 우리 도구. 경고가 없으면 LLM 없이 "안 잡음". 있으면 PR 검토와 같은 순서(상수 → LLM)로 판정. */
    static Map<String, Object> toolJudge(ApiBench.Sample s, String source, VerdictBatch batch, ContextExtractor extractor,
                                         OpenAiCompatibleClient client, ApiBench.WaitOnLimit llm) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (s.lines().isEmpty()) {
            r.put("warnings", 0);
            r.put("flagged", false);
            r.put("sec", 0.0);
            r.put("tokens", 0);
            return r;
        }
        Map<String, Object> j = ApiBench.judge(s, source, batch, extractor, client, llm);
        r.put("warnings", j.get("warnings"));
        r.put("constant", j.get("constant"));
        r.put("tp", j.get("tp"));
        r.put("fp", j.get("fp"));
        r.put("undecided", j.get("undecided"));
        r.put("flagged", !(Boolean) j.get("filtered")); // 진짜 또는 판정 못 함이 하나라도 남으면 사용자에게 보인다
        r.put("sec", j.get("sec"));
        r.put("tokens", j.get("tokens"));
        return r;
    }

    /** LLM 단독. 정적 분석 결과 없이 파일 전체를 준다. */
    static Map<String, Object> llmOnly(ApiBench.Sample s, String source, JsonNode schema, OpenAiCompatibleClient client,
                                       ApiBench.WaitOnLimit llm) {
        int cwe = ApiBench.CATEGORIES.get(s.category());
        String prompt = PROMPT.formatted(numbered(source));
        long started = System.nanoTime();
        long slept = llm.sleptMillis();
        long tokens = client.tokensUsed();
        List<Map<String, Object>> findings = new ArrayList<>();
        String error = null;
        try {
            JsonNode json = StructuredLlm.MAPPER.readTree(llm.generateJson(prompt, schema));
            for (JsonNode f : json.path("findings")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("cwe", f.path("cwe").asInt());
                m.put("line", f.path("line").asInt());
                m.put("reason", f.path("reason").asText());
                findings.add(m);
            }
        } catch (ApiBench.Stop e) {
            throw e;
        } catch (LlmException e) {
            if (e.getCause() instanceof ApiBench.Stop) {
                throw e;
            }
            error = e.getMessage();
        } catch (IOException e) {
            error = "JSON이 아닌 응답";
        }
        double sec = Math.round(((System.nanoTime() - started) / 1e6 - (llm.sleptMillis() - slept)) / 100.0) / 10.0;
        boolean flagged = findings.stream().anyMatch(f -> SAME_CWE.get(cwe).contains((Integer) f.get("cwe")));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("flagged", flagged);
        r.put("findings", findings);
        r.put("otherFindings", findings.stream().filter(f -> !SAME_CWE.get(cwe).contains((Integer) f.get("cwe"))).count());
        if (error != null) {
            r.put("error", error.length() > 200 ? error.substring(0, 200) : error);
        }
        r.put("sec", sec);
        r.put("tokens", client.tokensUsed() - tokens);
        return r;
    }

    /**
     * Benchmark임을 알려 주는 흔적을 지운다. 줄 수와 줄 번호는 그대로 둔다(Semgrep 경고 줄이 맞도록).
     * 라이선스 머리말 → 빈 주석 줄, 패키지·클래스 이름, URL의 분류 이름(/sqli-00/…), 자주 쓰는 변수 이름(param, bar 등).
     */
    static String rename(String source, String test) {
        String number = test.replaceAll("\\D", "").replaceFirst("^0+", "");
        List<String> lines = new ArrayList<>(source.lines().toList());
        int pkg = 0;
        while (pkg < lines.size() && !lines.get(pkg).startsWith("package ")) {
            pkg++;
        }
        for (int i = 0; i < pkg && pkg < lines.size(); i++) {
            lines.set(i, "//");
        }
        String out = String.join("\n", lines) + "\n";
        out = out.replace("org.owasp.benchmark", "com.example.shop")
                .replaceAll("\"/[a-z]+-\\d+/BenchmarkTest\\d+\"", "\"/api/h" + number + "\"")
                .replace(test, "OrderHandler" + number)
                .replaceAll("\\bBenchmarkTest(\\d+)", "OrderHandler$1")
                .replaceAll("\\bThingInterface\\b", "Processor")
                .replaceAll("\\bThingFactory\\b", "ProcessorFactory")
                .replaceAll("\\bdoSomething\\b", "transform")
                .replaceAll("\\bparam\\b", "userInput")
                .replaceAll("\\bbar\\b", "payload")
                .replaceAll("\\bthing\\b", "processor");
        return out;
    }

    static String numbered(String source) {
        StringBuilder b = new StringBuilder();
        List<String> lines = source.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            b.append(i + 1).append(": ").append(lines.get(i)).append('\n');
        }
        return b.toString();
    }

    static List<ApiBench.Sample> readSample(Path csv) throws IOException {
        List<ApiBench.Sample> samples = new ArrayList<>();
        for (String row : Files.readAllLines(csv, StandardCharsets.UTF_8)) {
            if (row.isBlank() || row.startsWith("#")) {
                continue;
            }
            String[] c = row.split(",", -1);
            List<Integer> lines = new ArrayList<>();
            for (String l : c[3].split(";")) {
                if (!l.isBlank()) {
                    lines.add(Integer.parseInt(l.trim()));
                }
            }
            samples.add(new ApiBench.Sample(c[0], c[1], Boolean.parseBoolean(c[2]), lines));
        }
        return samples;
    }

    private static String envOr(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    /** LLM 없이: Semgrep 경고 → 상수 판정까지만. 키 없이 돌려 보는 확인용. */
    static String staticSummary(List<ApiBench.Sample> samples, Path code) throws IOException {
        StringBuilder b = new StringBuilder("| 분류 | 진짜 중 Semgrep 경고 | 안전 중 Semgrep 경고 | 경고 중 상수로 걸러진 진짜 | 경고 중 상수로 걸러진 안전 |\n|---|---|---|---|---|\n");
        for (String category : List.of("sqli", "cmdi", "pathtraver", "xss", "전체")) {
            int real = 0, realWarn = 0, safe = 0, safeWarn = 0, realConst = 0, safeConst = 0;
            for (ApiBench.Sample s : samples) {
                if (!category.equals("전체") && !category.equals(s.category())) {
                    continue;
                }
                int cwe = ApiBench.CATEGORIES.get(s.category());
                boolean warned = !s.lines().isEmpty();
                boolean allConst = false;
                if (warned) {
                    String source = Files.readString(code.resolve(s.test() + ".java"));
                    allConst = s.lines().stream().allMatch(l -> ConstantArgs.isConstant(source, l, cwe));
                }
                if (s.real()) {
                    real++;
                    realWarn += warned ? 1 : 0;
                    realConst += allConst ? 1 : 0;
                } else {
                    safe++;
                    safeWarn += warned ? 1 : 0;
                    safeConst += allConst ? 1 : 0;
                }
            }
            b.append("| ").append(category).append(" | ").append(realWarn).append('/').append(real)
                    .append(" | ").append(safeWarn).append('/').append(safe)
                    .append(" | ").append(realConst).append('/').append(realWarn)
                    .append(" | ").append(safeConst).append('/').append(safeWarn).append(" |\n");
        }
        return b.toString();
    }
}

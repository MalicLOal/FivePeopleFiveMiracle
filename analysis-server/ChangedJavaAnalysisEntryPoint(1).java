package com.example.review.staticanalysis;

import com.example.review.staticanalysis.model.ChangedFile;
import com.example.review.staticanalysis.model.HunkFinding;
import com.example.review.staticanalysis.model.SpotBugsFinding;

import java.util.List;

/*
	코드 리뷰에서 바뀐 파일 목록을 받아,
  	컴파일하고 SpotBugs로 버그 패턴을 찾은 뒤, 실제로 변경된 줄(hunk)에
  	해당하는 결과만 남겨 저장한다.
 
    	Java 변경 -> 컴파일 -> SpotBugs -> Hunk 매칭 -> 후보 제한 -> 저장
 
	결과는 {@link AnalysisResult}의 하위 타입 중 하나로 표현된다.
	{@code Skipped}           : 분석할 Java 파일이 없음
	{@code CompilationFailed} : 컴파일 단계에서 실패
	{@code AnalysisFailed}    : SpotBugs 실행 단계에서 실패
	{@code Success}           : 분석 완료 (검출 0건도 여기에 해당)
 
	외부 의존성(컴파일러, SpotBugs, 저장소)은 모두 {@code Ports}의 인터페이스로
  	주입받으므로, 테스트에서는 가짜 구현으로 쉽게 교체할 수 있다.
 */
public final class ChangedJavaAnalysisEntryPoint {

    /* 변경된 Java 소스를 컴파일해 .class 파일을 만드는 단계 */
    private final Ports.JavaCompilationStep compiler;

    /* 컴파일된 클래스에 SpotBugs를 실행해 원시(raw) 검출 결과를 돌려주는 실행기 */
    private final Ports.SpotBugsRunner spotBugs;

    /* SpotBugs 결과 중 변경된 hunk(diff 구간)에 속하는 것만 골라 변환하는 변환기 */
    private final HunkFindingConverter converter;

    /* LLM에 넘길 후보 수가 너무 많지 않도록 개수를 제한하는 컴포넌트 */
    private final CandidateLimiter limiter;

    /* 최종 분석 결과를 리뷰 ID 기준으로 저장하는 저장소 */
    private final Ports.AnalysisResultRepository repository;

    /*생성자 주입*/
    public ChangedJavaAnalysisEntryPoint(Ports.JavaCompilationStep compiler,
                                         Ports.SpotBugsRunner spotBugs,
                                         HunkFindingConverter converter,
                                         CandidateLimiter limiter,
                                         Ports.AnalysisResultRepository repository) {
        this.compiler = compiler;
        this.spotBugs = spotBugs;
        this.converter = converter;
        this.limiter = limiter;
        this.repository = repository;
    }

    /*
     @param reviewId     결과를 저장할 때 사용할 리뷰 식별자
     @param changedFiles 이번 리뷰에서 변경된 전체 파일 목록
     @return 분석 결과 (Skipped / CompilationFailed / AnalysisFailed / Success 중 하나)
     */
    public AnalysisResult analyze(String reviewId, List<ChangedFile> changedFiles) {
        AnalysisResult result = run(changedFiles);
        repository.save(reviewId, result);
        return result;
    }

    /*
     실제 분석 파이프라인.
     각 단계에서 실패하면 즉시 해당 실패 결과를 반환하고 다음 단계로 넘어가지 않는다
     (조기 반환 방식). 모든 단계를 통과해야만 {@code Success}가 반환된다.
     */
    private AnalysisResult run(List<ChangedFile> changedFiles) {

        // 변경 파일 중 분석 가능한 Java 파일만 걸러낸다.
        List<ChangedFile> javaFiles = changedFiles.stream()
                .filter(ChangedFile::isAnalyzableJava)
                .toList();

        // 분석할 Java 파일이 하나도 없으면 실패가 아니라 "건너뜀"으로 처리한다.
        if (javaFiles.isEmpty()) {
            return new AnalysisResult.Skipped("변경된 Java 파일 없음");
        }

        // 컴파일러와 SpotBugs에 넘길 파일 경로 목록
        List<String> paths = javaFiles.stream().map(ChangedFile::path).toList();

        // 1) 컴파일
        // 실패는 반드시 CompilationFailed로만 표현한다.
        Ports.CompilationOutcome compiled;
        try {
            compiled = compiler.compile(paths);
        } catch (Exception e) {
            // 컴파일러 자체가 예외를 던진 경우 (환경 문제, 도구 오류 등)
            return new AnalysisResult.CompilationFailed("컴파일 단계 예외: " + e.getMessage());
        }

        // 컴파일러가 정상 종료했더라도 결과가 없거나 실패로 보고되면 실패 처리.
        // 실패 시에는 컴파일러 진단 메시지(diagnostics)를 그대로 남겨 원인을 추적할 수 있게 한다.
        if (compiled == null || !compiled.success()) {
            String diag = compiled == null ? "컴파일 결과 없음" : compiled.diagnostics();
            return new AnalysisResult.CompilationFailed(diag);
        }

        // 2) SpotBugs 실행
        // 컴파일된 클래스 디렉터리를 대상으로 분석하되, 변경된 파일(paths)로 범위를 한정한다.
        // 실행 자체가 실패하면 AnalysisFailed로 처리한다.
        List<SpotBugsFinding> raw;
        try {
            raw = spotBugs.run(compiled.classesDir(), paths);
        } catch (Exception e) {
            return new AnalysisResult.AnalysisFailed("SpotBugs 실행 실패: " + e.getMessage());
        }

        // null은 "검출 0건"과 다르다. 0건이면 빈 리스트가 와야 하므로 null은 비정상 상황으로 보고 실패 처리한다.
        if (raw == null) {
            return new AnalysisResult.AnalysisFailed("SpotBugs 결과 없음");
        }

        // 3) Hunk 매칭
        // SpotBugs는 파일 전체를 분석하므로, 이번 변경과 무관한 기존 코드의 문제도 검출된다.
        // 리뷰 대상은 "이번에 바뀐 줄"이므로, 변경 hunk와 겹치지 않는 결과는 제외한다.
        List<HunkFinding> matched = converter.convert(raw, javaFiles);

        // 4) 후보 제한
        // 이후 LLM에 넘길 때 비용·토큰 한도를 넘지 않도록 후보 개수를 줄인다.
        // imited.kept()      : 남긴 후보
        // limited.droppedCount(): 제한 때문에 버려진 후보 수
        CandidateLimiter.Limited limited = limiter.limit(matched);

        // 성공 결과에는 최종 후보와 함께 통계 정보를 담는다.
        // - raw.size()            : SpotBugs가 처음 검출한 전체 개수
        // - limited.droppedCount(): 개수 제한으로 잘려 나간 개수
        // (raw.size() - matched 개수 = hunk 밖이라 제외된 개수로 역산 가능)
        return new AnalysisResult.Success(limited.kept(), raw.size(), limited.droppedCount());
    }
}

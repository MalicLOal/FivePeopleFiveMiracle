package com.fivepeople.secureview.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * findings 테이블 = 경고 1건 + LLM 판정 (API 명세 "DB 테이블 > findings").
 * 분석 결과(형식 A)와 LLM 판정(형식 B)을 합쳐서 저장한다.
 */
@Entity
@Table(name = "findings")
public class Finding {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "analysis_id", nullable = false)
    private UUID analysisId;

    // ---- 형식 A: 정적 분석 결과 ----
    @Column(nullable = false, length = 10)
    private String cwe;

    @Column(nullable = false, length = 100)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 6)
    private Severity severity;

    @Column(length = 50)
    private String tool;

    @Column(name = "rule_id", length = 50)
    private String ruleId;

    @Lob
    @Column(name = "tool_message")
    private String toolMessage;

    @Column(nullable = false)
    private int line;

    // ---- 형식 B: 함수 추출(S4) ----
    @Column(name = "function_name", length = 100)
    private String functionName;

    @Column(name = "function_start_line")
    private Integer functionStartLine;

    @Column(name = "function_end_line")
    private Integer functionEndLine;

    @Lob
    @Column(name = "function_code")
    private String functionCode;

    // ---- 형식 B: LLM 판정(S5). 판정 전에는 null ----
    @Enumerated(EnumType.STRING)
    @Column(length = 25)
    private Verdict verdict;

    /** 근거 라인. DB에는 "24,27" 처럼 쉼표로 이어서 저장 */
    @Column(name = "evidence_lines", length = 100)
    private String evidenceLines;

    @Lob
    private String explanation;

    @Lob
    @Column(name = "attack_example")
    private String attackExample;

    @Column(name = "llm_model", length = 50)
    private String llmModel;

    protected Finding() {}

    /** 형식 A(분석 결과)로 경고를 만든다 */
    public Finding(UUID analysisId, String cwe, String title, Severity severity,
                   String tool, String ruleId, String toolMessage, int line) {
        this.analysisId = analysisId;
        this.cwe = cwe;
        this.title = title;
        this.severity = severity;
        this.tool = tool;
        this.ruleId = ruleId;
        this.toolMessage = toolMessage;
        this.line = line;
    }

    /** 형식 B의 function 부분 채우기 */
    public void setFunction(String name, int startLine, int endLine, String code) {
        this.functionName = name;
        this.functionStartLine = startLine;
        this.functionEndLine = endLine;
        this.functionCode = code;
    }

    /** 형식 B의 llm 부분 채우기 */
    public void setJudgement(Verdict verdict, List<Integer> evidenceLines,
                             String explanation, String attackExample, String model) {
        this.verdict = verdict;
        this.evidenceLines = evidenceLines.stream().map(String::valueOf).collect(Collectors.joining(","));
        this.explanation = explanation;
        this.attackExample = attackExample;
        this.llmModel = model;
    }

    public List<Integer> getEvidenceLineList() {
        if (evidenceLines == null || evidenceLines.isBlank()) return List.of();
        return Arrays.stream(evidenceLines.split(",")).map(String::trim).map(Integer::valueOf).toList();
    }

    /** "CWE-89" → 89 */
    public Integer getCweNumber() {
        try {
            return Integer.valueOf(cwe.replace("CWE-", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public UUID getId() { return id; }
    public UUID getAnalysisId() { return analysisId; }
    public String getCwe() { return cwe; }
    public String getTitle() { return title; }
    public Severity getSeverity() { return severity; }
    public String getTool() { return tool; }
    public String getRuleId() { return ruleId; }
    public String getToolMessage() { return toolMessage; }
    public int getLine() { return line; }
    public String getFunctionName() { return functionName; }
    public Integer getFunctionStartLine() { return functionStartLine; }
    public Integer getFunctionEndLine() { return functionEndLine; }
    public String getFunctionCode() { return functionCode; }
    public Verdict getVerdict() { return verdict; }
    public String getExplanation() { return explanation; }
    public String getAttackExample() { return attackExample; }
    public String getLlmModel() { return llmModel; }
}

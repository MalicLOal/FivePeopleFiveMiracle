SpotBugsService.java
역할: 컴파일된 Java 파일을 SpotBugs와 FindSecBugs로 분석하고 취약점 위치를 추출하는 클래스


import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class SpotBugsService {

    // Java 실행 프로그램의 경로
    // PATH에 등록되어 있다면 "java"라고 작성 가능
    private final String javaCommand;

    // SpotBugs 실행 파일(JAR)의 경로
    private final Path spotbugsJar;

    // FindSecBugs 플러그인 파일의 경로
    private final Path findSecBugsPlugin;

    // SpotBugs 분석 최대 실행 시간(3분)
    private static final long TIMEOUT_MINUTES = 3;

    // 생성자: SpotBugs와 FindSecBugs의 설치 경로를 전달받음
    public SpotBugsService(
            String javaCommand,
            Path spotbugsJar,
            Path findSecBugsPlugin) {

        this.javaCommand = javaCommand;
        this.spotbugsJar = spotbugsJar;
        this.findSecBugsPlugin = findSecBugsPlugin;
    }

    // SpotBugs를 이용한 정적 분석 실행 함수
    public SpotBugsResult analyze(
            Path classDir,
            Path sourceDir,
            List<Path> dependencyPaths,
            Path reportFile) throws Exception {

        // 컴파일된 .class 파일이 저장된 폴더가 존재하는지 확인
        if (!Files.isDirectory(classDir)) {
            throw new IllegalArgumentException(
                "컴파일 결과 폴더가 없습니다.");
        }

        // 원본 Java 소스 코드 폴더가 존재하는지 확인
        if (!Files.isDirectory(sourceDir)) {
            throw new IllegalArgumentException(
                "소스 코드 폴더가 없습니다.");
        }

        // SpotBugs JAR 파일이 존재하는지 확인
        if (!Files.isRegularFile(spotbugsJar)) {
            throw new IllegalArgumentException(
                "SpotBugs JAR 파일이 없습니다.");
        }

        // FindSecBugs 플러그인 파일이 존재하는지 확인
        if (!Files.isRegularFile(findSecBugsPlugin)) {
            throw new IllegalArgumentException(
                "FindSecBugs 플러그인이 없습니다.");
        }

        // XML 보고서를 저장할 디렉터리 생성
        Files.createDirectories(
            reportFile.toAbsolutePath().getParent()
        );

        // SpotBugs 실행에 필요한 명령어 목록 생성
        List<String> command = new ArrayList<>();

        // Java 실행 명령어 추가
        command.add(javaCommand);

        // JAR 파일을 실행하는 옵션
        command.add("-jar");

        // SpotBugs JAR 파일 경로 추가
        command.add(spotbugsJar.toString());

        // SpotBugs를 텍스트 기반 명령줄 모드로 실행
        command.add("-textui");

        // FindSecBugs 플러그인을 SpotBugs에 등록
        command.add("-pluginList");
        command.add(findSecBugsPlugin.toString());

        // 낮은 우선순위까지 포함하여 분석 결과 수집
        command.add("-low");

        // 분석 정확도를 높이는 정밀 분석 옵션
        command.add("-effort:max");

        // 분석 결과를 XML 파일로 저장
        command.add(
            "-xml:withMessages=" +
            reportFile.toAbsolutePath()
        );

        // 취약점이 발견된 실제 Java 소스 코드 위치 지정
        // 이를 통해 XML에 소스 파일명과 줄 번호를 기록할 수 있음
        command.add("-sourcepath");
        command.add(sourceDir.toAbsolutePath().toString());

        // 외부 라이브러리가 존재하는 경우 클래스패스 설정
        if (dependencyPaths != null
                && !dependencyPaths.isEmpty()) {

            // 여러 라이브러리 경로를 운영체제에 맞는 구분자로 연결
            String classpath = String.join(
                File.pathSeparator,

                dependencyPaths.stream()
                    .map(path ->
                        path.toAbsolutePath().toString())
                    .toList()
            );

            // 외부 라이브러리 경로를 SpotBugs에 전달
            command.add("-auxclasspath");
            command.add(classpath);
        }

        // 실제 분석할 컴파일 결과 폴더 지정
        command.add(classDir.toAbsolutePath().toString());

        // SpotBugs 실행 로그를 저장할 파일 경로 지정
        Path logFile = reportFile.resolveSibling(
            "spotbugs.log"
        );

        // 외부 프로그램 실행을 위한 ProcessBuilder 생성
        ProcessBuilder builder =
            new ProcessBuilder(command);

        // 표준 오류 출력도 표준 출력과 함께 처리
        builder.redirectErrorStream(true);

        // 실행 로그를 파일에 기록
        builder.redirectOutput(logFile.toFile());

        // SpotBugs 프로세스 실행
        Process process = builder.start();

        // 지정된 시간 동안 분석이 완료되는지 대기
        boolean finished = process.waitFor(
            TIMEOUT_MINUTES,
            TimeUnit.MINUTES
        );

        // 제한 시간 내에 분석이 완료되지 않은 경우
        if (!finished) {

            // 실행 중인 SpotBugs 프로세스 강제 종료
            process.destroyForcibly();

            // 시간 초과 예외 발생
            throw new IllegalStateException(
                "SpotBugs 분석 시간이 초과되었습니다."
            );
        }

        // 실행 로그 파일이 존재하면 내용을 읽어옴
        String executionLog = Files.exists(logFile)
            ? Files.readString(
                logFile,
                StandardCharsets.UTF_8)
            : "";

        // 프로세스 종료 코드 확인
        // 0이 아니면 실행 실패로 처리
        if (process.exitValue() != 0) {
            throw new IllegalStateException(
                "SpotBugs 실행 실패: " + executionLog
            );
        }

        // XML 결과 파일이 정상적으로 생성되었는지 확인
        if (!Files.isRegularFile(reportFile)) {
            throw new IOException(
                "SpotBugs XML 결과 파일이 생성되지 않았습니다."
            );
        }

        // 생성된 XML 파일에서 취약점 정보 추출
        List<SpotBugsFinding> findings =
            parseReport(reportFile);

        // 전체 분석 결과를 객체로 만들어 반환
        return new SpotBugsResult(
            true,
            reportFile,
            executionLog,
            findings
        );
    }

    // SpotBugs가 생성한 XML 보고서를 분석하는 함수
    private List<SpotBugsFinding> parseReport(
            Path reportFile) throws Exception {

        // 발견된 취약점 정보를 저장할 리스트
        List<SpotBugsFinding> findings =
            new ArrayList<>();

        // XML 문서를 읽기 위한 설정 객체 생성
        DocumentBuilderFactory factory =
            DocumentBuilderFactory.newInstance();

        // XML 외부 엔티티 공격 방지
        // DOCTYPE 선언 자체를 허용하지 않음
        factory.setFeature(
            "http://apache.org/xml/features/disallow-doctype-decl",
            true
        );

        // 외부 일반 엔티티 비활성화
        factory.setFeature(
            "http://xml.org/sax/features/external-general-entities",
            false
        );

        // 외부 파라미터 엔티티 비활성화
        factory.setFeature(
            "http://xml.org/sax/features/external-parameter-entities",
            false
        );

        // 외부 DTD 접근 차단
        factory.setAttribute(
            XMLConstants.ACCESS_EXTERNAL_DTD, ""
        );

        // 외부 XML 스키마 접근 차단
        factory.setAttribute(
            XMLConstants.ACCESS_EXTERNAL_SCHEMA, ""
        );

        // XML 문서를 읽는 객체 생성
        DocumentBuilder builder =
            factory.newDocumentBuilder();

        // 지정된 XML 파일을 실제 문서 객체로 변환
        Document document =
            builder.parse(reportFile.toFile());

        // XML에서 BugInstance 태그를 모두 가져옴
        // BugInstance 하나가 하나의 탐지 결과에 해당
        NodeList bugInstances =
            document.getElementsByTagName("BugInstance");

        // 발견된 BugInstance를 하나씩 검사
        for (int i = 0;
                i < bugInstances.getLength(); i++) {

            // 현재 취약점 정보를 Element 객체로 변환
            Element bug =
                (Element) bugInstances.item(i);

            // FindSecBugs가 탐지한 규칙 이름 가져오기
            String bugType =
                bug.getAttribute("type");

            // 탐지 규칙 이름을 CWE 번호로 변환
            String cwe = findCwe(bugType);

            // 프로젝트에서 지정한 CWE가 아니라면 제외
            if (cwe == null) {
                continue;
            }

            // 취약점 우선순위 가져오기
            String priority =
                bug.getAttribute("priority");

            // XML에서 취약점에 대한 상세 설명 가져오기
            String message =
                getTagText(bug, "LongMessage");

            // 상세 설명이 없다면 간단한 설명을 가져옴
            if (message.isBlank()) {
                message =
                    getTagText(bug, "ShortMessage");
            }

            // 취약점이 발견된 소스 코드 위치 정보 가져오기
            NodeList sourceLines =
                bug.getElementsByTagName("SourceLine");

            // 소스 위치 정보를 저장할 변수 초기화
            String fileName = "";
            String className = "";
            int startLine = -1;
            int endLine = -1;

            // 취약점에 연결된 소스 위치를 하나씩 검사
            for (int j = 0;
                    j < sourceLines.getLength(); j++) {

                // 현재 소스 위치 정보를 Element로 변환
                Element line =
                    (Element) sourceLines.item(j);

                // Java 소스 파일 이름 가져오기
                String sourceFile =
                    line.getAttribute("sourcefile");

                // 취약점 시작 줄 번호 가져오기
                String start =
                    line.getAttribute("start");

                // 파일 이름과 시작 줄 번호가 존재하는지 확인
                if (!sourceFile.isBlank()
                        && !start.isBlank()) {

                    // 발견된 파일 이름 저장
                    fileName = sourceFile;

                    // Java 클래스 이름 저장
                    className =
                        line.getAttribute("classname");

                    // 시작 줄 번호를 정수로 변환
                    startLine =
                        Integer.parseInt(start);

                    // 끝 줄 번호 가져오기
                    String end =
                        line.getAttribute("end");

                    // 끝 줄이 없으면 시작 줄과 동일하게 설정
                    // 끝 줄이 있다면 정수로 변환하여 저장
                    endLine = end.isBlank()
                        ? startLine
                        : Integer.parseInt(end);

                    // 첫 번째 유효한 소스 위치를 사용하고 반복 종료
                    break;
                }
            }

            // 추출한 취약점 정보를 객체로 생성하여 리스트에 저장
            findings.add(
                new SpotBugsFinding(
                    bugType,
                    cwe,
                    message,
                    fileName,
                    startLine,
                    endLine,
                    className,
                    priority
                )
            );
        }

        // 모든 취약점 정보를 저장한 리스트 반환
        return findings;
    }

    // XML에서 지정한 태그의 내용을 가져오는 함수
    private String getTagText(
            Element element,
            String tagName) {

        // 지정된 이름의 XML 태그 검색
        NodeList nodes =
            element.getElementsByTagName(tagName);

        // 해당 태그가 존재하지 않으면 빈 문자열 반환
        if (nodes.getLength() == 0) {
            return "";
        }

        // 태그 내부의 텍스트 내용 반환
        return nodes.item(0).getTextContent();
    }

    // FindSecBugs 규칙 이름을 프로젝트 CWE 분류로 변환하는 함수
    private String findCwe(String bugType) {

        // FindSecBugs 규칙 이름과 CWE 번호를 연결하는 매핑 테이블
        Map<String, String> cweMapping = Map.ofEntries(

            // CWE-89 : SQL Injection
            Map.entry("SQL_INJECTION", "CWE-89"),
            Map.entry("SQL_INJECTION_JDBC", "CWE-89"),
            Map.entry("SQL_INJECTION_JPA", "CWE-89"),
            Map.entry("SQL_INJECTION_JDO", "CWE-89"),
            Map.entry("SQL_INJECTION_HIBERNATE", "CWE-89"),
            Map.entry("SQL_INJECTION_SPRING_JDBC", "CWE-89"),
            Map.entry("SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE", "CWE-89"),
            Map.entry("SQL_PREPARED_STATEMENT_GENERATED_FROM_NONCONSTANT_STRING", "CWE-89"),

            // CWE-79 : Cross-Site Scripting(XSS)
            Map.entry("XSS_SERVLET", "CWE-79"),
            Map.entry("XSS_JSP_PRINT", "CWE-79"),
            Map.entry("XSS_REQUEST_WRAPPER", "CWE-79"),

            // CWE-78 : OS Command Injection
            Map.entry("COMMAND_INJECTION", "CWE-78"),

            // CWE-22 : Path Traversal
            Map.entry("PATH_TRAVERSAL_IN", "CWE-22"),
            Map.entry("PATH_TRAVERSAL_OUT", "CWE-22"),

            // CWE-798 : 프로젝트에서 통합 관리하는 하드코딩 자격 증명 분류
            // 실제 세부 CWE는 비밀번호 CWE-259, 키 CWE-321로 구분될 수 있음
            Map.entry("HARD_CODE_PASSWORD", "CWE-798"),
            Map.entry("HARD_CODE_KEY", "CWE-798")
        );

        // 전달받은 규칙 이름에 해당하는 CWE 번호 반환
        // 등록되지 않은 규칙이면 null 반환
        return cweMapping.get(bugType);
    }
}

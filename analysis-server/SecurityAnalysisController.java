SecurityAnalysisController.java
역할: Java 컴파일과 SpotBugs 정적 분석을 연결하는 클래스


import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

public class SecurityAnalysisController {

    // Java 파일을 전달받아 컴파일하고 보안 취약점을 분석하는 함수
    public void analyzeJavaFile(
            String fileName,
            byte[] source) throws Exception {

        // 1. Java 컴파일 서비스 객체 생성
        JavaCompileService compiler =
            new JavaCompileService();

        // 2. 사용자가 업로드한 Java 소스 코드를 컴파일
        CompileResult compileResult =
            compiler.compile(fileName, source);

        System.out.println("===== Java 컴파일 결과 =====");

        // 3. 컴파일 성공 여부 확인
        if (!compileResult.isSuccess()) {

            // 컴파일에 실패한 경우 실패 메시지 출력
            System.out.println("컴파일 실패");

            // 컴파일 과정에서 발생한 오류 정보 출력
            for (Object diagnostic :
                    compileResult.getDiagnostics()) {

                System.out.println(diagnostic);
            }

            // 컴파일이 실패했으므로 정적 분석을 진행하지 않음
            return;
        }

        // 컴파일 성공 메시지 출력
        System.out.println("컴파일 성공");

        // 4. SpotBugs JAR 파일 경로 설정
        Path spotbugsJar = Paths.get(
            "C:/tools/spotbugs/lib/spotbugs.jar"
        );

        // 5. FindSecBugs 플러그인 파일 경로 설정
        Path findSecBugsPlugin = Paths.get(
            "C:/tools/findsecbugs/findsecbugs-plugin.jar"
        );

        // 6. SpotBugsService 객체 생성
        // Java 실행 명령어, SpotBugs 경로, FindSecBugs 경로 전달
        SpotBugsService spotBugs =
            new SpotBugsService(
                "java",
                spotbugsJar,
                findSecBugsPlugin
            );

        // 7. 컴파일 결과가 저장된 폴더 경로 가져오기
        Path classDir =
            compileResult.getOutputDir();

        // 8. 원본 Java 소스 코드가 저장된 폴더 경로 가져오기
        // 컴파일 결과 폴더의 상위 폴더에서 src 폴더를 찾음
        Path sourceDir =
            classDir.getParent().resolve("src");

        // 9. SpotBugs 분석 결과를 저장할 XML 파일 경로 설정
        Path reportFile =
            classDir.getParent().resolve(
                "spotbugs-report.xml"
            );

        // 10. SpotBugs 정적 분석 실행
        // 컴파일 결과 폴더, 소스 폴더, 외부 라이브러리, XML 경로 전달
        SpotBugsResult result =
            spotBugs.analyze(
                classDir,
                sourceDir,
                Collections.emptyList(),
                reportFile
            );

        // 11. 정적 분석 결과 출력
        System.out.println();
        System.out.println("===== 정적 분석 결과 =====");

        // SpotBugs 분석 실행 성공 여부 출력
        System.out.println(
            "분석 성공 여부: " + result.isSuccess()
        );

        // 생성된 XML 보고서 경로 출력
        System.out.println(
            "XML 보고서: " + result.getReportFile()
        );

        // 발견된 취약점의 전체 개수 출력
        System.out.println(
            "발견된 취약점 수: " +
            result.getFindings().size()
        );

        // 12. 발견된 취약점 정보를 하나씩 출력
        for (SpotBugsFinding finding :
                result.getFindings()) {

            System.out.println("-------------------------");

            // 취약점의 CWE 번호 출력
            System.out.println(
                "CWE: " + finding.getCwe()
            );

            // FindSecBugs가 탐지한 규칙 이름 출력
            System.out.println(
                "탐지 규칙: " + finding.getBugType()
            );

            // 취약점이 발견된 파일 이름 출력
            System.out.println(
                "파일명: " + finding.getFileName()
            );

            // 취약점이 발견된 Java 클래스 출력
            System.out.println(
                "클래스: " + finding.getClassName()
            );

            // 취약점이 시작되는 줄 번호 출력
            System.out.println(
                "시작 줄: " + finding.getStartLine()
            );

            // 취약점이 끝나는 줄 번호 출력
            System.out.println(
                "끝 줄: " + finding.getEndLine()
            );

            // 취약점 우선순위 출력
            System.out.println(
                "우선순위: " + finding.getPriority()
            );

            // 취약점에 대한 상세 설명 출력
            System.out.println(
                "설명: " + finding.getMessage()
            );
        }

        // 모든 분석 작업 종료
        System.out.println();
        System.out.println("===== 분석 종료 =====");
    }
}

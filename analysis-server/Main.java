Main.java
역할: 실제 분석을 시작하는 실행 클래스


import java.nio.file.Files;
import java.nio.file.Path;

public class Main {

    public static void main(String[] args)
            throws Exception {

        // 분석할 Java 파일의 경로 지정
        Path javaFile = Path.of("Main.java");

        // Java 파일의 내용을 byte 배열로 읽어옴
        byte[] source = Files.readAllBytes(javaFile);

        // 보안 분석을 담당하는 Controller 객체 생성
        SecurityAnalysisController controller =
            new SecurityAnalysisController();

        // Java 파일 이름과 소스 코드를 전달하여 분석 시작
        controller.analyzeJavaFile(
            javaFile.getFileName().toString(),
            source
        );
    }
}

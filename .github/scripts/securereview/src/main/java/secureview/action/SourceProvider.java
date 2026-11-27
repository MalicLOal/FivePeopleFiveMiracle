package secureview.action;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** head 커밋 기준 파일 전체 내용을 읽는다. */
public interface SourceProvider {

    Optional<String> read(String repoPath);

    /** 폴더에서 읽는다. Action에서는 checkout한 작업 폴더, 데모에서는 demo/head. */
    static SourceProvider fromDirectory(Path root) {
        Path base = root.toAbsolutePath().normalize();
        return repoPath -> {
            Path p = base.resolve(repoPath).normalize();
            if (!p.startsWith(base) || !Files.isRegularFile(p)) {
                return Optional.empty(); // "../" 로 작업 폴더 밖을 읽으려는 경로 차단
            }
            try {
                return Optional.of(Files.readString(p, StandardCharsets.UTF_8));
            } catch (IOException e) {
                return Optional.empty();
            }
        };
    }
}

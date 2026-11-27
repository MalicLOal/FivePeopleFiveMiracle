package secureview.action.diff;

import java.util.List;

/** Diff 안의 파일 하나와 그 파일의 Hunk 목록. */
public record FileDiff(String path, boolean newFile, boolean deleted, boolean binary, List<Hunk> hunks) {

    public FileDiff {
        hunks = List.copyOf(hunks);
    }
}

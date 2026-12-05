import java.nio.file.Path;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
public class CompileResult {
    private final boolean success; private final Path outputDir;
    private final List<Diagnostic<? extends JavaFileObject>> diagnostics;
    public CompileResult(boolean s, Path o, List<Diagnostic<? extends JavaFileObject>> d){success=s;outputDir=o;diagnostics=d;}
    public boolean isSuccess(){return success;}
    public Path getOutputDir(){return outputDir;}
    public List<Diagnostic<? extends JavaFileObject>> getDiagnostics(){return diagnostics;}
}

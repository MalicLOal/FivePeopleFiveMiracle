import java.util.*;
import java.time.Duration;
import secureview.action.review.CodeFix;
import secureview.action.validation.*;
import secureview.action.validation.SuggestionValidator.Warning;
public class IntegrationSmoke {
    static int count;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);count++;System.out.println("PASS: "+name);}
    public static void main(String[] args)throws Exception {
        String source="public class Demo { int value = 1; }";
        var fix=List.of(new CodeFix(1,1,"public class Demo { int value = 2; }"));
        var targets=Set.of(new Warning("DEMO","stable"));
        check(JavaCompileValidator.compile("Demo.java",source),"compile valid source");
        check(!JavaCompileValidator.compile("Demo.java","public class Demo { int x = missing; }"),"reject unresolved symbol");
        try(var mock=new MockAnalysisServer()){
            var adapter=new StaticAnalyzerAdapter(mock.endpoint(),"test-key",Duration.ofSeconds(3));
            check(CompileCheckedValidation.validate("Demo.java",source,fix,targets,adapter).passed(),"mock HTTP before/after");
            check(mock.calls.get()==2,"two HTTP scans");
            int before=mock.calls.get();
            check(!CompileCheckedValidation.validate("Demo.java",source,List.of(new CodeFix(1,1,"public class Demo { int x = missing; }")),targets,adapter).passed() && mock.calls.get()==before,"compile failure blocks HTTP");
            for(String mode:List.of("persistent","error","malformed","incomplete")){
                mock.mode=mode;
                check(!CompileCheckedValidation.validate("Demo.java",source,fix,targets,adapter).passed(),"reject "+mode);
            }
            mock.mode="normal";
            check(!CompileCheckedValidation.validate("Demo.java",source,fix,targets,new StaticAnalyzerAdapter(mock.endpoint(),"wrong",Duration.ofSeconds(3))).passed(),"reject authentication failure");
            mock.mode="slow";
            check(!CompileCheckedValidation.validate("Demo.java",source,fix,targets,new StaticAnalyzerAdapter(mock.endpoint(),"test-key",Duration.ofMillis(100))).passed(),"reject timeout");
        }
        System.out.println("PASS: "+count+" mock/compile checks (not real analyzer)");
    }
}

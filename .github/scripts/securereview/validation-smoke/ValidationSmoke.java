import java.util.*;
import secureview.action.review.CodeFix;
import secureview.action.validation.*;
import secureview.action.validation.SuggestionValidator.Warning;
public class ValidationSmoke {
 public static void main(String[] args) throws Exception {
  var w = new Warning("DEMO", "stable");
  String source = "class Demo { int value = 1; }";
  var fix = new CodeFix(1,1,"class Demo { int value = 2; }");
  SuggestionValidator.Analyzer analyzer = (p,s) -> s.contains("= 1") ? Set.of(w) : Set.of();
  if (!SuggestionValidator.validate("Demo.java",source,List.of(fix),Set.of(w),analyzer).passed()) throw new AssertionError();
  if (SuggestionValidator.validate("Demo.java",source,List.of(fix),Set.of(w),null).passed()) throw new AssertionError();
  if (SuggestionValidator.validate("Demo.java",source,List.of(new CodeFix(1,1,"class {")),Set.of(w),analyzer).passed()) throw new AssertionError();
  if (SuggestionValidator.validate("Demo.java",source,List.of(fix),Set.of(w),(p,s)->Set.of(w)).passed()) throw new AssertionError();
  if (AdoptionMetrics.compare(Set.of(w),Set.of(),true).resolutionRate()!=100.0) throw new AssertionError();
  if (AdoptionMetrics.compare(Set.of(w),Set.of(),false).unknown()!=1) throw new AssertionError();
  var dir=java.nio.file.Files.createTempDirectory("sr-test");
  var file=dir.resolve("snapshot.bin");
  try {
   var previous=new WarningSnapshot("repo/pr/file","a",Set.of(w));
   previous.save(file);
   var loaded=WarningSnapshot.load(file);
   if(!previous.equals(loaded)) throw new AssertionError();
   if(loaded.compareNext(new WarningSnapshot("repo/pr/file","b",Set.of()),true).resolutionRate()!=100.0) throw new AssertionError();
   if(loaded.compareNext(new WarningSnapshot("other","b",Set.of()),true).unknown()!=1) throw new AssertionError();
  } finally {java.nio.file.Files.deleteIfExists(file);java.nio.file.Files.deleteIfExists(dir);}
  System.out.println("PASS: 9 checks");
 }
}

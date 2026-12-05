package secureview.action.validation;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import secureview.action.validation.SuggestionValidator.Warning;
/** Caller supplies trusted PR identity and complete analyzer results. */
public record WarningSnapshot(String scope, String commit, Set<Warning> warnings) {
 public WarningSnapshot { Objects.requireNonNull(scope); Objects.requireNonNull(commit); warnings=Set.copyOf(warnings); }
 public void save(Path file) throws IOException {
  try(var out=new DataOutputStream(Files.newOutputStream(file, StandardOpenOption.CREATE_NEW))) {
   out.writeUTF("SR1"); out.writeUTF(scope); out.writeUTF(commit); out.writeInt(warnings.size());
   for(var w:warnings){out.writeUTF(w.rule());out.writeUTF(w.fingerprint());}
  }
 }
 public static WarningSnapshot load(Path file) throws IOException {
  try(var in=new DataInputStream(Files.newInputStream(file))) {
   if(!in.readUTF().equals("SR1")) throw new IOException("version");
   String scope=in.readUTF(), commit=in.readUTF(); int count=in.readInt();
   if(count<0 || count>100000) throw new IOException("count");
   Set<Warning> warnings=new HashSet<>();
   for(int i=0;i<count;i++) if(!warnings.add(new Warning(in.readUTF(),in.readUTF()))) throw new IOException("duplicate");
   if(in.read()!=-1) throw new IOException("trailing data");
   return new WarningSnapshot(scope,commit,warnings);
  }
 }
 public AdoptionMetrics.Result compareNext(WarningSnapshot next, boolean complete) {
  return AdoptionMetrics.compare(warnings,next==null?null:next.warnings(),complete && next!=null && scope.equals(next.scope()) && !commit.equals(next.commit()));
 }
}

import java.nio.file.Files;
import java.nio.file.Paths;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Modifica play.template2.compile.GTJavaCompileToClass di gt-engine 1.1 per ecj 3.33 (Play 1.9).
 *
 * <p>L'ecj recente chiede all'INameEnvironment se il nome della classe in compilazione e' un
 * package: GTJavaCompileToClass$1.isPackage risponde di si' perche' la classe non e' ancora
 * caricabile, e la compilazione del template fallisce con "The type ... collides with a
 * package". isPackage consulta per prima cosa la mappa packagesCache: questo programma
 * aggiunge all'inizio di compile(String className, String source) l'istruzione
 * {@code packagesCache.put(className, Boolean.FALSE)}.</p>
 *
 * <p>Si usa la classe del jar originale (i sorgenti pubblicati di gt-engine non coincidono con
 * il jar distribuito con fastergt 1.10). Uso: java PatchGTJavaCompileToClass in.class out.class</p>
 */
public class PatchGTJavaCompileToClass {

  private static final String OWNER = "play/template2/compile/GTJavaCompileToClass";

  public static void main(String[] args) throws Exception {
    ClassReader reader = new ClassReader(Files.readAllBytes(Paths.get(args[0])));
    ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
    int[] patched = {0};
    reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
      @Override
      public MethodVisitor visitMethod(int access, String name, String desc, String signature,
          String[] exceptions) {
        MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
        if (!"compile".equals(name) || !desc.startsWith("(Ljava/lang/String;Ljava/lang/String;)")) {
          return mv;
        }
        patched[0]++;
        return new MethodVisitor(Opcodes.ASM9, mv) {
          @Override
          public void visitCode() {
            super.visitCode();
            visitVarInsn(Opcodes.ALOAD, 0);
            visitFieldInsn(Opcodes.GETFIELD, OWNER, "packagesCache", "Ljava/util/Map;");
            visitVarInsn(Opcodes.ALOAD, 1);
            visitFieldInsn(Opcodes.GETSTATIC, "java/lang/Boolean", "FALSE", "Ljava/lang/Boolean;");
            visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/Map", "put",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true);
            visitInsn(Opcodes.POP);
          }
        };
      }
    }, 0);
    if (patched[0] != 1) {
      throw new IllegalStateException("metodo compile(String, String) non trovato");
    }
    Files.write(Paths.get(args[1]), writer.toByteArray());
  }
}

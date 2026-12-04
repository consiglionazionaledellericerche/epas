/*
 * Sorgente di gt-engine 1.1 (https://github.com/mbknor/gt-engine,
 * src/main/java/play/template2/compile/GTGroovyCompileToClass.java) modificato per Groovy 3:
 * il campo interno CompilationUnit.phaseOperations, letto per riflessione come LinkedList[],
 * in Groovy 3 e' un Deque[]. Le classi generate sono lette con l'API pubblica
 * (compile(Phases.CLASS_GENERATION) e getClasses()), che esiste anche in Groovy 2.
 * Le classi annidate dell'originale (GTCompilationUnit e la GroovyClassOperation anonima) non
 * servono piu' e build.sh le toglie dal jar.
 */
package play.template2.compile;

import groovy.lang.GroovyClassLoader;
import org.codehaus.groovy.control.*;
import org.codehaus.groovy.control.messages.Message;
import org.codehaus.groovy.control.messages.SyntaxErrorMessage;
import org.codehaus.groovy.syntax.SyntaxException;
import org.codehaus.groovy.tools.GroovyClass;
import play.template2.GTLineMapper;
import play.template2.GTTemplateLocation;
import play.template2.exceptions.GTCompilationException;
import play.template2.exceptions.GTCompilationExceptionWithSourceInfo;

import java.util.ArrayList;
import java.util.List;


public class GTGroovyCompileToClass {

    private final ClassLoader parentClassLoader;

    public GTGroovyCompileToClass(ClassLoader parentClassLoader) {
        this.parentClassLoader = parentClassLoader;
    }

    public GTJavaCompileToClass.CompiledClass[] compileGroovySource( GTTemplateLocation templateLocation, GTLineMapper lineMapper, String groovySource) {

        final List<GroovyClass> groovyClassesForThisTemplate = new ArrayList<GroovyClass>();

        GroovyClassLoader classLoader = new GroovyClassLoader(parentClassLoader);

        CompilerConfiguration compilerConfiguration = new CompilerConfiguration();
        compilerConfiguration.setSourceEncoding("utf-8"); // ouf
        // Groovy 3: i campi interni di CompilationUnit (phaseOperations) non sono piu' accessibili;
        // si compila fino alla generazione delle classi e si leggono con l'API pubblica
        CompilationUnit compilationUnit = new CompilationUnit(compilerConfiguration, null, null,
                new GroovyClassLoader(GTGroovyCompileToClass.class.getClassLoader()));
        compilationUnit.addSource(new SourceUnit("", groovySource, compilerConfiguration, classLoader, compilationUnit.getErrorCollector()));

        try {
            compilationUnit.compile(Phases.CLASS_GENERATION);
            groovyClassesForThisTemplate.addAll(compilationUnit.getClasses());
        } catch (MultipleCompilationErrorsException e) {
            if (e.getErrorCollector().getErrorCount() == 0 ) {
                throw new GTCompilationException("Error compiling groovy", e);
            }

            Message errorMessage = e.getErrorCollector().getError(0);
            if ( errorMessage instanceof SyntaxErrorMessage) {
                SyntaxException se = ((SyntaxErrorMessage)errorMessage).getCause();
                throw new GTCompilationExceptionWithSourceInfo(se.getOriginalMessage(), templateLocation, lineMapper.translateLineNo(se.getLine()));
            }

            throw new GTCompilationException("Error compiling groovy", e);
        }

        GTJavaCompileToClass.CompiledClass[] result = new GTJavaCompileToClass.CompiledClass[groovyClassesForThisTemplate.size()];
        for ( int i=0; i < result.length; i++) {
            GroovyClass groovyClass = groovyClassesForThisTemplate.get(i);
            result[i] = new GTJavaCompileToClass.CompiledClass( groovyClass.getName(), groovyClass.getBytes() );
        }

        return result;
    }
}

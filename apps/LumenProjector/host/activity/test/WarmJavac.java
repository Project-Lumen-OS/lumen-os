// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * WarmJavac: the javac of test/menu_mutate.py, kept warm in one JVM for every mutant of a run. Each stdin line is
 * LOG, then the javac arguments, separated by tabs; the compile runs in this JVM (the javac of the JDK, the same
 * compiler as the javac command: menu_mutate.py stops unless both give byte-identical class files for the unmutated
 * tree) with its messages in LOG, and the answer is the line "rc N". A cold javac of the suite's compile list takes
 * about 3.3 s on builder-llm, a warm one about 0.9 s.
 *   java test/WarmJavac.java
 */
public final class WarmJavac {
    public static void main(String[] args) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line; (line = in.readLine()) != null; ) {
            String[] f = line.split("\t");
            int rc;
            try (OutputStream log = new FileOutputStream(f[0])) {
                rc = javac.run(null, log, log, Arrays.copyOfRange(f, 1, f.length));
            }
            System.out.println("rc " + rc);
            System.out.flush();
        }
    }
}

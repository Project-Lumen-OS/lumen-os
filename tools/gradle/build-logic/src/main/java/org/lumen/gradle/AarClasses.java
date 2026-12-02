// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.gradle.api.artifacts.transform.InputArtifact;
import org.gradle.api.artifacts.transform.TransformAction;
import org.gradle.api.artifacts.transform.TransformOutputs;
import org.gradle.api.artifacts.transform.TransformParameters;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.provider.Provider;
import org.gradle.work.DisableCachingByDefault;

/**
 * The classes.jar of an Android library (.aar) for a plain JVM classpath: Robolectric's androidx.test parts are
 * published as AARs, and without the Android Gradle Plugin nothing else unpacks them.
 */
@DisableCachingByDefault(because = "an unzip is cheaper than a cache lookup")
public abstract class AarClasses implements TransformAction<TransformParameters.None> {
    @InputArtifact
    public abstract Provider<FileSystemLocation> getInputArtifact();

    @Override
    public void transform(TransformOutputs outputs) {
        File aar = getInputArtifact().get().getAsFile();
        File jar = outputs.file(aar.getName().replaceAll("\\.aar$", "") + ".jar");
        try (ZipFile z = new ZipFile(aar)) {
            ZipEntry e = z.getEntry("classes.jar");
            if (e == null) {
                new JarOutputStream(Files.newOutputStream(jar.toPath())).close();
                return;
            }
            try (InputStream in = z.getInputStream(e)) {
                Files.copy(in, jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("cannot unpack " + aar, ex);
        }
    }
}

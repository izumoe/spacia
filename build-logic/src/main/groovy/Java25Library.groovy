import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Attributes
import java.util.zip.ZipEntry
import org.gradle.api.artifacts.transform.CacheableTransform
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

/** Exposes the Java 25 view to NeoForge's module package scanner. */
@CacheableTransform
abstract class Java25Library implements TransformAction<TransformParameters.None> {
    @InputArtifact
    @PathSensitive(PathSensitivity.NAME_ONLY)
    abstract Provider<FileSystemLocation> getInputArtifact()

    @Override
    void transform(TransformOutputs outputs) {
        def input = inputArtifact.get().asFile
        new JarFile(input, true, JarFile.OPEN_READ, Runtime.Version.parse('25')).withCloseable { jar ->
            if (!jar.isMultiRelease()) {
                outputs.file(input)
                return
            }
            def manifest = jar.manifest
            manifest.mainAttributes.remove(new Attributes.Name('Multi-Release'))
            new JarOutputStream(new FileOutputStream(outputs.file(input.name)), manifest).withCloseable { output ->
                jar.versionedStream().withCloseable { entries ->
                    entries.filter { !it.directory && it.name != JarFile.MANIFEST_NAME }.forEach { entry ->
                        def target = new ZipEntry(entry.name)
                        target.time = 0
                        output.putNextEntry(target)
                        jar.getInputStream(entry).withCloseable { it.transferTo(output) }
                        output.closeEntry()
                    }
                }
            }
        }
    }
}

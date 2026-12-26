import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createTempFile

internal fun withTempFile(test: (File) -> Unit) = withScratch(createTempFile().toFile(), test)

internal fun withTempDirectory(test: (File) -> Unit) = withScratch(createTempDirectory().toFile(), test)

private fun withScratch(
    path: File,
    test: (File) -> Unit,
) {
    try {
        test(path)
    } finally {
        path.deleteRecursively()
    }
}

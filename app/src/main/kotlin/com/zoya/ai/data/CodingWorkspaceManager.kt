package com.zoya.ai.data

import android.content.Context
import com.zoya.ai.model.CodingLanguageOption
import com.zoya.ai.model.WorkspaceFileEntry
import java.io.File

sealed class WorkspaceWriteOutcome {
    data class Written(val relativePath: String) : WorkspaceWriteOutcome()
    data class OverwriteConfirmationNeeded(val existingPaths: List<String>) : WorkspaceWriteOutcome()
    data class Rejected(val reason: String) : WorkspaceWriteOutcome()
}

data class ParsedCodingOutput(
    val explanation: String,
    val files: Map<String, String>
)

object CodingWorkspaceManager {

    private const val WORKSPACE_DIR_NAME = "zoya_workspace"
    private val FILE_BLOCK_REGEX = Regex(
        "\\[FILE:([^\\]\\r\\n]+)\\]\\s*\\n([\\s\\S]*?)\\n\\[/FILE\\]",
        RegexOption.IGNORE_CASE
    )
    private val FENCED_FALLBACK_REGEX = Regex("```(?:[a-zA-Z0-9_+-]+)?\\s*\\n([\\s\\S]*?)```")

    fun getWorkspaceRoot(context: Context): File {
        val dir = File(context.filesDir, WORKSPACE_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun seedStarterFilesIfEmpty(rootDir: File) {
        if (!rootDir.exists()) rootDir.mkdirs()
        if (listWorkspaceFiles(rootDir).isEmpty()) {
            val welcomeKotlin = File(rootDir, "src/Main.kt")
            welcomeKotlin.parentFile?.mkdirs()
            welcomeKotlin.writeText(
                """
                package com.zoya.workspace

                fun main() {
                    println("Namaste from ZOYA AI Coding Workspace!")
                }
                """.trimIndent()
            )
        }
    }

    fun sanitizeRelativePath(rawPath: String): String? {
        val normalized = rawPath.trim()
            .replace('\\', '/')
            .trimStart('/')
        if (normalized.isEmpty() || normalized.contains("..") || normalized.contains('\u0000')) {
            return null
        }
        return normalized
    }

    fun listWorkspaceFiles(rootDir: File): List<WorkspaceFileEntry> {
        if (!rootDir.exists()) return emptyList()
        val rootCanonical = rootDir.canonicalPath
        return rootDir.walkTopDown()
            .filter { it.isFile }
            .mapNotNull { file ->
                val canonical = file.canonicalPath
                if (!canonical.startsWith(rootCanonical)) return@mapNotNull null
                val rel = file.relativeTo(rootDir).path.replace('\\', '/')
                WorkspaceFileEntry(relativePath = rel, sizeBytes = file.length())
            }
            .sortedBy { it.relativePath }
            .toList()
    }

    fun readFile(rootDir: File, relativePath: String): String? {
        val safePath = sanitizeRelativePath(relativePath) ?: return null
        val target = File(rootDir, safePath)
        val rootCanonical = rootDir.canonicalPath
        if (!target.canonicalPath.startsWith(rootCanonical) || !target.exists() || !target.isFile) {
            return null
        }
        return target.readText(Charsets.UTF_8)
    }

    fun writeFilesSafely(
        rootDir: File,
        filesToWrite: Map<String, String>,
        allowOverwrite: Boolean
    ): WorkspaceWriteOutcome {
        if (filesToWrite.isEmpty()) {
            return WorkspaceWriteOutcome.Rejected("No files to write.")
        }
        val rootCanonical = rootDir.canonicalPath
        val validated = linkedMapOf<String, Pair<File, String>>()
        val existingConflicts = mutableListOf<String>()

        for ((rawPath, content) in filesToWrite) {
            val safeRel = sanitizeRelativePath(rawPath)
                ?: return WorkspaceWriteOutcome.Rejected("Blocked unsafe file path: $rawPath")
            val target = File(rootDir, safeRel)
            if (!target.canonicalPath.startsWith(rootCanonical)) {
                return WorkspaceWriteOutcome.Rejected("Blocked path traversal outside workspace: $rawPath")
            }
            if (target.exists()) {
                existingConflicts.add(safeRel)
            }
            validated[safeRel] = target to content
        }

        if (existingConflicts.isNotEmpty() && !allowOverwrite) {
            return WorkspaceWriteOutcome.OverwriteConfirmationNeeded(existingConflicts)
        }

        for ((_, pair) in validated) {
            val (target, content) = pair
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
        }

        return WorkspaceWriteOutcome.Written(validated.keys.first())
    }

    fun deleteFile(rootDir: File, relativePath: String): Boolean {
        val safeRel = sanitizeRelativePath(relativePath) ?: return false
        val target = File(rootDir, safeRel)
        if (!target.canonicalPath.startsWith(rootDir.canonicalPath)) return false
        return target.exists() && target.delete()
    }

    fun parseAiCodingResponse(
        rawResponse: String,
        fallbackLanguage: CodingLanguageOption
    ): ParsedCodingOutput {
        val files = linkedMapOf<String, String>()
        var explanation = rawResponse

        val matches = FILE_BLOCK_REGEX.findAll(rawResponse).toList()
        if (matches.isNotEmpty()) {
            for (m in matches) {
                val rawPath = m.groupValues[1].trim()
                val safePath = sanitizeRelativePath(rawPath) ?: fallbackLanguage.defaultFilePath
                val body = m.groupValues[2].trimEnd()
                files[safePath] = body
                explanation = explanation.replace(m.value, "")
            }
        } else {
            val codeMatch = FENCED_FALLBACK_REGEX.find(rawResponse)
            if (codeMatch != null) {
                files[fallbackLanguage.defaultFilePath] = codeMatch.groupValues[1].trimEnd()
                explanation = explanation.replace(codeMatch.value, "")
            }
        }

        return ParsedCodingOutput(
            explanation = explanation.replace(Regex("\\n{3,}"), "\n\n").trim(),
            files = files
        )
    }

    fun buildOfflineScaffold(option: CodingLanguageOption): Pair<String, Map<String, String>> {
        return when (option) {
            CodingLanguageOption.KOTLIN -> "Kotlin coroutine starter created." to mapOf(
                "src/Main.kt" to """
                    package com.zoya.app

                    fun greet(name: String): String = "Namaste, ${'$'}name!"

                    fun main() {
                        println(greet("Rehan Boss"))
                    }
                """.trimIndent()
            )
            CodingLanguageOption.JAVA -> "Java starter created." to mapOf(
                "src/Main.java" to """
                    public class Main {
                        public static void main(String[] args) {
                            System.out.println("Namaste from ZOYA AI Java Workspace!");
                        }
                    }
                """.trimIndent()
            )
            CodingLanguageOption.PYTHON -> "Python script starter created." to mapOf(
                "main.py" to """
                    def greet(user: str) -> str:
                        return f"Namaste {user}! ZOYA Python helper ready."

                    if __name__ == "__main__":
                        print(greet("Rehan Boss"))
                """.trimIndent()
            )
            CodingLanguageOption.WEB -> "HTML/CSS/JS bundle created." to mapOf(
                "index.html" to """
                    <!DOCTYPE html>
                    <html lang="en">
                    <head>
                      <meta charset="UTF-8" />
                      <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                      <title>ZOYA Web Demo</title>
                      <link rel="stylesheet" href="styles.css" />
                    </head>
                    <body>
                      <main class="card">
                        <h1>ZOYA AI Web Starter</h1>
                        <button id="btn">Say Hello</button>
                        <p id="out"></p>
                      </main>
                      <script src="app.js"></script>
                    </body>
                    </html>
                """.trimIndent(),
                "styles.css" to """
                    body { margin: 0; font-family: system-ui, sans-serif; background: #07080d; color: #f8fafc; display: grid; place-items: center; min-height: 100vh; }
                    .card { padding: 2rem; border-radius: 16px; background: #101423; border: 1px solid #2a3154; text-align: center; }
                    button { background: #7c3aed; color: #fff; border: 0; padding: 0.7rem 1.2rem; border-radius: 10px; cursor: pointer; }
                """.trimIndent(),
                "app.js" to """
                    document.getElementById("btn").addEventListener("click", () => {
                      document.getElementById("out").textContent = "Namaste Rehan Boss!";
                    });
                """.trimIndent()
            )
            CodingLanguageOption.ANDROID_PROJECT -> "Android Compose screen scaffold created." to mapOf(
                "app/src/main/kotlin/MainActivity.kt" to """
                    package com.example.zoyaapp

                    import android.os.Bundle
                    import androidx.activity.ComponentActivity
                    import androidx.activity.compose.setContent
                    import androidx.compose.material3.MaterialTheme
                    import androidx.compose.material3.Text

                    class MainActivity : ComponentActivity() {
                        override fun onCreate(savedInstanceState: Bundle?) {
                            super.onCreate(savedInstanceState)
                            setContent {
                                MaterialTheme {
                                    Text("Hello from ZOYA Android Scaffold!")
                                }
                            }
                        }
                    }
                """.trimIndent(),
                "app/build.gradle.kts" to """
                    plugins {
                        id("com.android.application")
                        id("org.jetbrains.kotlin.android")
                    }
                    android {
                        namespace = "com.example.zoyaapp"
                        compileSdk = 35
                        defaultConfig {
                            minSdk = 26
                            targetSdk = 35
                        }
                    }
                """.trimIndent()
            )
            CodingLanguageOption.GITHUB_ACTIONS -> "GitHub Actions Android APK workflow scaffold created." to mapOf(
                ".github/workflows/android-ci.yml" to """
                    name: Android CI
                    on:
                      push:
                        branches: [main]
                    jobs:
                      build:
                        runs-on: ubuntu-latest
                        steps:
                          - uses: actions/checkout@v4
                          - uses: actions/setup-java@v4
                            with:
                              distribution: temurin
                              java-version: '17'
                          - uses: gradle/actions/setup-gradle@v4
                          - run: gradle testDebugUnitTest assembleDebug
                """.trimIndent()
            )
        }
    }
}

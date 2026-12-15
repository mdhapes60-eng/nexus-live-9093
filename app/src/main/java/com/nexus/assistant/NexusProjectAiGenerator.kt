package com.nexus.assistant

import android.content.Context
import org.json.JSONObject

object NexusProjectAiGenerator {
    fun generate(context: Context, spec: NexusProjectSpec, previousFiles: List<NexusGeneratedFile> = emptyList(), onProgress: (String) -> Unit = {}): List<NexusGeneratedFile> {
        val provider = context.getSharedPreferences("nexus_settings", Context.MODE_PRIVATE).getString("provider", "Auto") ?: "Auto"
        val platformRules = when (spec.kind) {
            NexusProjectKind.ANDROID_APP -> """
                Android project: Gradle Kotlin DSL, Android Gradle Plugin 8.7.3,
                Kotlin 2.0.21, compileSdk 35, minSdk 23, Java 17.
                REQUIRED EXACT PATHS (these exact strings are mandatory):
                settings.gradle.kts
                build.gradle.kts
                gradle.properties
                app/build.gradle.kts
                app/src/main/AndroidManifest.xml
                app/src/main/java/com/nexus/generated/MainActivity.kt
                .github/workflows/android.yml
                MainActivity.kt MUST contain package com.nexus.generated.
                Workflow must run gradle assembleDebug and upload
                app/build/outputs/apk/debug/app-debug.apk as artifact nexus-test-apk.
                Keep dependencies minimal and code compilable. No secrets in source.
            """.trimIndent()
            NexusProjectKind.WEBSITE -> """
                Create a complete responsive static website with index.html, style.css,
                app.js and README.md. Use accessible semantic HTML, mobile layout and
                functional interactions. Do not claim it is deployed.
            """.trimIndent()
            NexusProjectKind.HTML_GAME -> """
                Create a complete playable HTML5 mobile game with index.html, style.css,
                app.js and README.md. Use Canvas or DOM rendering, touch controls, responsive
                full-screen layout, clear start/restart flow, score/state and polished effects.
                The project will be packaged into an Android APK using an offline WebView wrapper.
            """.trimIndent()
            NexusProjectKind.GODOT_GAME -> """
                Create a Godot 4 project with project.godot, Main.tscn, main.gd and README.md.
                Use GDScript 2, valid scene references and mobile-friendly controls where relevant.
                Do not claim an Android APK can be exported without Godot export templates.
            """.trimIndent()
        }
        val previousProjectContext = if (previousFiles.isEmpty()) "এটি নতুন project; আগের source নেই।" else buildString {
            append("এটি আগের চলমান project-এর নতুন version। আগের feature, design, working interactions ও file structure অকারণে বাদ দেবে না। User-এর নতুন নির্দেশনা অনুযায়ী প্রয়োজনীয় পরিবর্তন করে সব প্রয়োজনীয় file-এর সম্পূর্ণ updated source ফেরত দেবে.\n")
            var remaining = 52000
            previousFiles.take(16).forEach { file ->
                if (remaining > 0) {
                    val content = file.content.take(remaining.coerceAtMost(9000))
                    append("\n--- EXISTING FILE: " + file.path + " ---\n")
                    append(content)
                    append("\n--- END FILE ---\n")
                    remaining -= content.length
                }
            }
        }
        val prompt = """
            You are NEXUS, a senior software engineer. Generate the actual usable source
            version for this project. If previous source is provided, update that same project,
            preserve its existing working features and return complete updated files. Return ONLY valid JSON in this exact shape:
            {"files":[{"path":"relative/path","content":"complete file text"}]}
            Project name: ${spec.name}
            Project type: ${spec.kind.label}
            User requirements:
            ${spec.description}
            Existing project source and revision rules:
            $previousProjectContext
            Technical requirements:
            $platformRules
            Quality rules:
            - Produce 5 to 14 complete files, not a plan, pseudo-code, TODOs or placeholder-only scaffold.
            - For a revision, do not remove previously working features unless the user explicitly asks; return all required full files.
            - Every file must contain its full source. Keep each file below 45,000 characters.
            - Paths must be relative, unique, case-insensitive unique, and contain no .. segments.
            - Do not include API keys, passwords, tokens, signing credentials or private user data.
            - Add a README with build/run instructions and clearly identify current limitations.
            - Use Bengali UI text where it fits the requested product.
            - Ensure imports, package names, filenames and references are consistent.
            - Escape JSON strings correctly. Do not wrap the JSON in Markdown fences.
        """.trimIndent()
        onProgress("AI ${if (provider == "Auto") "Auto" else provider} দিয়ে source code তৈরি করছে…")
        var receivedCharacters = 0
        var nextProgressMark = 1200
        val response = AiClient.askStreaming(context, provider, prompt) { piece ->
            receivedCharacters += piece.length
            if (receivedCharacters >= nextProgressMark) {
                onProgress("AI source response আসছে… ${receivedCharacters / 1000} হাজার অক্ষর পাওয়া গেছে")
                nextProgressMark += 1200
            }
        }
        val jsonText = response.trim().removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val root = JSONObject(jsonText)
        val array = root.optJSONArray("files") ?: throw IllegalStateException("AI response-এ files তালিকা পাওয়া যায়নি।")
        if (array.length() !in 1..30) throw IllegalStateException("AI সর্বোচ্চ ৩০টি ফাইল তৈরি করতে পারবে।")
        val files = (0 until array.length()).map { i ->
            val item = array.optJSONObject(i) ?: throw IllegalStateException("AI-এর ফাইল #${i + 1} সঠিক JSON নয়।")
            NexusGeneratedFile(item.optString("path").replace("\\", "/").trimStart('/'), item.optString("content"))
        }.toMutableList()

        if (spec.kind == NexusProjectKind.ANDROID_APP) {
            val requiredMain = "app/src/main/java/com/nexus/generated/MainActivity.kt"
            val mainIndex = files.indexOfFirst { it.path == requiredMain }
            if (mainIndex < 0) {
                val alternate = files.indexOfFirst {
                    it.path.substringAfterLast('/') == "MainActivity.kt" &&
                        it.path.startsWith("app/src/main/java/")
                }
                if (alternate >= 0) {
                    files[alternate] = files[alternate].copy(path = requiredMain)
                }
            }
            // Supply only missing build-critical files from a known-good minimal Android scaffold.
            val scaffold = NexusProjectScaffold.starterFiles(spec)
            val required = listOf(
                "settings.gradle.kts", "build.gradle.kts", "gradle.properties",
                "app/build.gradle.kts", "app/src/main/AndroidManifest.xml", requiredMain,
                ".github/workflows/android.yml", "README.md"
            )
            val existing = files.map { it.path }.toMutableSet()
            required.forEach { path ->
                if (path !in existing) {
                    val fallback = scaffold.firstOrNull { it.path == path }
                        ?: throw IllegalStateException("NEXUS scaffold-এ প্রয়োজনীয় ফাইল পাওয়া যায়নি: $path")
                    files.add(fallback)
                    existing.add(path)
                }
            }
            // Always use the verified NEXUS workflow so artifact naming matches the downloader.
            val workflow = scaffold.first { it.path == ".github/workflows/android.yml" }
            files.removeAll { it.path == workflow.path }
            files.add(workflow)
        } else {
            val invalid = NexusProjectLifecycle.validateGeneratedFiles(files)
            if (invalid != null) throw IllegalStateException("AI source যাচাই ব্যর্থ: $invalid")
            val required = when (spec.kind) {
                NexusProjectKind.WEBSITE, NexusProjectKind.HTML_GAME -> listOf("index.html", "style.css", "app.js")
                else -> listOf("project.godot", "Main.tscn", "main.gd")
            }
            val missing = required.filterNot { path -> files.any { it.path == path } }
            if (missing.isNotEmpty()) throw IllegalStateException("AI source-এ প্রয়োজনীয় ফাইল নেই: ${missing.joinToString()}")
        }
        val result = files.distinctBy { it.path }
        val invalid = NexusProjectLifecycle.validateGeneratedFiles(result)
        if (invalid != null) throw IllegalStateException("AI source যাচাই ব্যর্থ: $invalid")
        onProgress("Source যাচাই সম্পন্ন • ${result.size}টি ফাইল প্রস্তুত")
        return result
    }
}

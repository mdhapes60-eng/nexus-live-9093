package com.nexus.assistant

import android.content.Context
import org.json.JSONObject

object NexusProjectAiGenerator {
    fun generate(context: Context, spec: NexusProjectSpec, onProgress: (String) -> Unit = {}): List<NexusGeneratedFile> {
        val provider = context.getSharedPreferences("nexus_settings", Context.MODE_PRIVATE).getString("provider", "Auto") ?: "Auto"
        val platformRules = when (spec.kind) {
            NexusProjectKind.ANDROID_APP -> """
                Android project: Gradle Kotlin DSL, Android Gradle Plugin compatible with Gradle 8.9,
                Kotlin 2.0.21, compileSdk 35, minSdk 23, Java 17. Include settings.gradle.kts,
                root build.gradle.kts, gradle.properties, app/build.gradle.kts,
                app/src/main/AndroidManifest.xml, a complete MainActivity.kt and
                .github/workflows/android.yml that runs gradle assembleDebug and uploads
                app/build/outputs/apk/debug/app-debug.apk as artifact nexus-test-apk.
                Keep dependencies minimal and code compilable. No secrets in source.
            """.trimIndent()
            NexusProjectKind.WEBSITE -> """
                Create a complete responsive static website with index.html, style.css,
                app.js and README.md. Use accessible semantic HTML, mobile layout and
                functional interactions. Do not claim it is deployed.
            """.trimIndent()
            NexusProjectKind.GODOT_GAME -> """
                Create a Godot 4 project with project.godot, Main.tscn, main.gd and README.md.
                Use GDScript 2, valid scene references and mobile-friendly controls where relevant.
                Do not claim an Android APK can be exported without Godot export templates.
            """.trimIndent()
        }
        val prompt = """
            You are NEXUS, a senior software engineer. Generate the actual first usable source
            version for this project. Return ONLY valid JSON in this exact shape:
            {"files":[{"path":"relative/path","content":"complete file text"}]}
            Project name: ${spec.name}
            Project type: ${spec.kind.label}
            User requirements:
            ${spec.description}
            Technical requirements:
            $platformRules
            Quality rules:
            - Produce 5 to 14 complete files, not a plan, pseudo-code, TODOs or placeholder-only scaffold.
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
            NexusGeneratedFile(item.optString("path"), item.optString("content"))
        }
        val invalid = NexusProjectLifecycle.validateGeneratedFiles(files)
        if (invalid != null) throw IllegalStateException("AI source যাচাই ব্যর্থ: $invalid")
        val required = when (spec.kind) {
            NexusProjectKind.ANDROID_APP -> listOf("settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts", "app/src/main/AndroidManifest.xml", "app/src/main/java/com/nexus/generated/MainActivity.kt")
            NexusProjectKind.WEBSITE -> listOf("index.html", "style.css", "app.js")
            NexusProjectKind.GODOT_GAME -> listOf("project.godot", "Main.tscn", "main.gd")
        }
        val paths = files.map { it.path }.toSet()
        val missing = required.filterNot { it in paths }
        if (missing.isNotEmpty()) throw IllegalStateException("AI source-এ প্রয়োজনীয় ফাইল নেই: ${missing.joinToString()}")
        if (spec.kind == NexusProjectKind.ANDROID_APP) {
            val workflow = NexusProjectScaffold.starterFiles(spec).firstOrNull { it.path == ".github/workflows/android.yml" }
            if (workflow != null) {
                val stableFiles = files.filterNot { it.path == ".github/workflows/android.yml" } + workflow
                val err = NexusProjectLifecycle.validateGeneratedFiles(stableFiles)
                if (err != null) throw IllegalStateException(err)
                return stableFiles
            }
        }
        return files
    }
}

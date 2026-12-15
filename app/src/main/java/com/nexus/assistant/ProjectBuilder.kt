package com.nexus.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class NexusProjectKind(val id: String, val label: String) {
    ANDROID_APP("android", "Android App"), WEBSITE("website", "Website"), GODOT_GAME("godot", "Godot Game");
    companion object { fun fromId(value: String) = values().firstOrNull { it.id == value } ?: ANDROID_APP }
}
enum class NexusBuildStage { DRAFT, GENERATING, UPLOADING, QUEUED, BUILDING, TEST_READY, FEEDBACK, FINAL_REQUESTED, RELEASED, FAILED }

data class NexusProjectSpec(
    val id: String, val name: String, val kind: NexusProjectKind, val description: String,
    val repository: String? = null, val branch: String = "main",
    val stage: NexusBuildStage = NexusBuildStage.DRAFT, val version: Int = 1, val finalBuild: Boolean = false
) {
    fun validate(): String? {
        if (!name.matches(Regex("[A-Za-z0-9][A-Za-z0-9 _.-]{1,39}"))) return "প্রজেক্টের নাম ২–৪০ অক্ষরের হতে হবে।"
        if (description.isBlank()) return "প্রজেক্টের কাজের বিবরণ লিখতে হবে।"
        if (description.length > 12000) return "বিবরণ ১২,০০০ অক্ষরের মধ্যে রাখো।"
        return null
    }
    fun toJson() = JSONObject().put("id", id).put("name", name).put("kind", kind.id)
        .put("description", description).put("repository", repository ?: JSONObject.NULL)
        .put("branch", branch).put("stage", stage.name).put("version", version).put("finalBuild", finalBuild)
}
data class NexusGeneratedFile(val path: String, val content: String)

object NexusProjectScaffold {
    fun starterFiles(spec: NexusProjectSpec): List<NexusGeneratedFile> = when (spec.kind) {
        NexusProjectKind.WEBSITE -> website(spec)
        NexusProjectKind.ANDROID_APP -> androidApp(spec)
        NexusProjectKind.GODOT_GAME -> godotGame(spec)
    }
    private fun website(s: NexusProjectSpec) = listOf(
        NexusGeneratedFile("index.html", "<!doctype html>\n<html lang=\"bn\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + html(s.name) + "</title><link rel=\"stylesheet\" href=\"style.css\"></head><body><main><small>BUILT WITH NEXUS</small><h1>" + html(s.name) + "</h1><p>" + html(s.description) + "</p><button id=\"start\">শুরু করো</button><p id=\"status\" aria-live=\"polite\"></p></main><script src=\"app.js\"></script></body></html>"),
        NexusGeneratedFile("style.css", "*{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0b0716;color:white;font-family:system-ui}main{width:min(680px,92vw);padding:48px;border:1px solid #49346b;border-radius:28px;background:linear-gradient(145deg,#281747,#110d1d)}h1{font-size:clamp(2.4rem,8vw,4.8rem);color:#c5a6ff}p{line-height:1.7;color:#d8cfe8}button{border:0;border-radius:999px;padding:13px 24px;background:#9b6cff;color:white;font-weight:700}"),
        NexusGeneratedFile("app.js", "document.getElementById('start').addEventListener('click',()=>{document.getElementById('status').textContent='প্রজেক্ট প্রস্তুত—এখন কাস্টমাইজ করো।'});"),
        NexusGeneratedFile("README.md", "# " + s.name + "\n\n" + s.description + "\n\nNEXUS starter website. Review and customize before publishing.\n")
    )
    private fun androidApp(s: NexusProjectSpec) = listOf(
        NexusGeneratedFile("settings.gradle.kts", "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\nrootProject.name = \"" + slug(s.name) + "\"\ninclude(\":app\")\n"),
        NexusGeneratedFile("build.gradle.kts", "plugins { id(\"com.android.application\") version \"8.7.3\" apply false; id(\"org.jetbrains.kotlin.android\") version \"2.0.21\" apply false }\n"),
        NexusGeneratedFile("gradle.properties", "org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\nkotlin.code.style=official\n"),
        NexusGeneratedFile("app/build.gradle.kts", "plugins { id(\"com.android.application\"); id(\"org.jetbrains.kotlin.android\") }\nandroid { namespace = \"com.nexus.generated\"; compileSdk = 35; defaultConfig { applicationId = \"com.nexus.generated\"; minSdk = 23; targetSdk = 35; versionCode = 1; versionName = \"0.1.0\" }; compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }; kotlinOptions { jvmTarget = \"17\" } }\n"),
        NexusGeneratedFile("app/src/main/AndroidManifest.xml", "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"><application android:theme=\"@android:style/Theme.Material.Light.NoActionBar\" android:label=\"" + xml(s.name) + "\"><activity android:name=\".MainActivity\" android:exported=\"true\"><intent-filter><action android:name=\"android.intent.action.MAIN\"/><category android:name=\"android.intent.category.LAUNCHER\"/></intent-filter></activity></application></manifest>"),
        NexusGeneratedFile("app/src/main/java/com/nexus/generated/MainActivity.kt", "package com.nexus.generated\nimport android.app.Activity\nimport android.os.Bundle\nimport android.graphics.Color\nimport android.view.Gravity\nimport android.widget.LinearLayout\nimport android.widget.TextView\nclass MainActivity : Activity() { override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); val root=LinearLayout(this).apply { orientation=1; gravity=Gravity.CENTER; setPadding(32,32,32,32); setBackgroundColor(Color.rgb(15,10,28)) }; root.addView(TextView(this).apply { text=\"" + kotlin(s.name) + "\"; textSize=28f; setTextColor(Color.WHITE); gravity=Gravity.CENTER }); root.addView(TextView(this).apply { text=\"" + kotlin(s.description.take(500)) + "\"; textSize=16f; setTextColor(Color.LTGRAY); gravity=Gravity.CENTER }); setContentView(root) } }\n"),
        NexusGeneratedFile(".github/workflows/android.yml", "name: NEXUS Test APK\non: [push, workflow_dispatch]\npermissions: { contents: read }\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v4\n      - uses: actions/setup-java@v4\n        with: { distribution: temurin, java-version: '17' }\n      - uses: gradle/actions/setup-gradle@v4\n        with: { gradle-version: '8.9' }\n      - run: gradle --no-daemon assembleDebug\n      - uses: actions/upload-artifact@v4\n        with:\n          name: nexus-test-apk\n          path: app/build/outputs/apk/debug/app-debug.apk\n          if-no-files-found: error\n"),
        NexusGeneratedFile("README.md", "# " + s.name + "\n\n" + s.description + "\n\nNEXUS Android starter. Test build only; not a signed release.\n")
    )
    private fun godotGame(s: NexusProjectSpec) = listOf(
        NexusGeneratedFile("project.godot", "; Engine configuration file.\nconfig_version=5\n[application]\nconfig/name=\"" + godot(s.name) + "\"\nrun/main_scene=\"res://Main.tscn\"\n[rendering]\nrenderer/rendering_method=\"gl_compatibility\"\nrenderer/rendering_method.mobile=\"gl_compatibility\"\n"),
        NexusGeneratedFile("Main.tscn", "[gd_scene load_steps=2 format=3]\n[ext_resource type=\"Script\" path=\"res://main.gd\" id=\"1\"]\n[node name=\"Main\" type=\"Node2D\"]\nscript = ExtResource(\"1\")\n"),
        NexusGeneratedFile("main.gd", "extends Node2D\nfunc _ready() -> void:\n    print(\"" + godot(s.name) + " — NEXUS starter scene\")\n    queue_redraw()\nfunc _draw() -> void:\n    draw_rect(Rect2(Vector2(24, 24), Vector2(260, 100)), Color(\"#24153f\"), true)\n    draw_string(ThemeDB.fallback_font, Vector2(40, 82), \"" + godot(s.name) + "\", HORIZONTAL_ALIGNMENT_LEFT, -1, 22, Color.WHITE)\n"),
        NexusGeneratedFile("README.md", "# " + s.name + "\n\n" + s.description + "\n\nGodot 4 starter project. Open project.godot in Godot 4 to continue.\n")
    )
    private fun slug(v: String) = v.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "nexus-project" }
    private fun html(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun xml(v: String) = html(v).replace("'", "&apos;")
    private fun kotlin(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
    private fun godot(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
}

object NexusProjectLedger {
    private const val PREFS = "nexus_project_ledger"
    fun save(context: Context, spec: NexusProjectSpec) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString("projects", "[]")) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        for (i in 0 until old.length()) { val item = old.optJSONObject(i) ?: continue; if (item.optString("id") != spec.id) next.put(item) }
        next.put(spec.toJson())
        prefs.edit().putString("projects", next.toString()).apply()
    }
    fun find(context: Context, id: String): NexusProjectSpec? {
        val a = try { JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("projects", "[]")) } catch (_: Exception) { return null }
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") == id) return NexusProjectSpec(
                o.optString("id"), o.optString("name"), NexusProjectKind.fromId(o.optString("kind")), o.optString("description"),
                o.optString("repository").takeIf { it.isNotBlank() && it != "null" }, o.optString("branch", "main"),
                try { NexusBuildStage.valueOf(o.optString("stage")) } catch (_: Exception) { NexusBuildStage.DRAFT },
                o.optInt("version", 1), o.optBoolean("finalBuild", false)
            )
        }
        return null
    }
}

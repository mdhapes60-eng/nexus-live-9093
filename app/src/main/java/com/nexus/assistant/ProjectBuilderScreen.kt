package com.nexus.assistant

import android.content.Context
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Composable
fun ProjectBuilderScreen(
    context: Context,
    initialKind: NexusProjectKind = NexusProjectKind.ANDROID_APP,
    initialDescription: String = "",
    onArtifactReady: (File) -> Unit = {},
    onWebsitePreviewReady: (File) -> Unit = {},
    onArtifactsCleared: () -> Unit = {}
) {
    var name by remember { mutableStateOf("") }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }
    var kind by remember(initialKind) { mutableStateOf(initialKind) }
    var spec by remember { mutableStateOf<NexusProjectSpec?>(null) }
    var files by remember { mutableStateOf<List<NexusGeneratedFile>>(emptyList()) }
    var status by remember { mutableStateOf("প্রজেক্টের ধরন, নাম ও কাজের বিবরণ দিয়ে শুরু করো।") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var iconBytes by remember { mutableStateOf<ByteArray?>(null) }
    var iconName by remember { mutableStateOf("") }
    var apkFile by remember { mutableStateOf<File?>(null) }
    var websitePreviewFile by remember { mutableStateOf<File?>(null) }
    val scope = rememberCoroutineScope()
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes == null || bytes.isEmpty()) status = "আইকন ফাইল পড়া যায়নি।"
                else if (bytes.size > 5 * 1024 * 1024) status = "আইকন ৫ MB-এর মধ্যে রাখো।"
                else {
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw IllegalArgumentException("PNG, JPG বা WebP ছবি নির্বাচন করো।")
                    val output = ByteArrayOutputStream()
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                    val png = output.toByteArray()
                    if (png.size > 5 * 1024 * 1024) throw IllegalArgumentException("PNG আইকন ৫ MB-এর বেশি; ছোট ছবি বেছে নাও।")
                    iconBytes = png
                    iconName = uri.lastPathSegment?.substringAfterLast('/')?.take(50) ?: "project-icon"
                    status = "প্রজেক্ট আইকন PNG হিসেবে প্রস্তুত।"
                }
            } catch (e: Exception) { status = "আইকন পড়া যায়নি: ${e.message}" }
        }
    }

    fun makeProject() {
        val draft = spec?.takeIf { it.stage == NexusBuildStage.DRAFT && it.name == name.trim() && it.kind == kind }
            ?.copy(description = description.trim())
            ?: NexusProjectSpec(UUID.randomUUID().toString(), name.trim(), kind, description.trim())
        val invalid = draft.validate()
        if (invalid != null) { status = invalid; return }
        val token = KeyVault.read(context, "GitHub")
        if (token.isBlank()) { status = "আগে Settings → GitHub থেকে Token Connect করো।"; return }
        if (AiClient.providers.none { it != "Auto" && KeyVault.read(context, it).isNotBlank() }) {
            status = "আগে Settings-এ Gemini, Groq বা অন্য AI Provider-এর API Key যোগ করো।"; return
        }
        busy = true
        files = emptyList()
        apkFile = null
        websitePreviewFile = null
        context.getSharedPreferences("nexus_project_artifact", Context.MODE_PRIVATE).edit().remove("path").apply()
        context.getSharedPreferences("nexus_project_preview", Context.MODE_PRIVATE).edit().remove("path").apply()
        onArtifactsCleared()
        spec = NexusProjectLifecycle.updateStage(context, draft, NexusBuildStage.GENERATING)
        status = "AI source generation শুরু হচ্ছে…"
        scope.launch {
            try {
                val generated = withContext(Dispatchers.IO) {
                    NexusProjectAiGenerator.generate(context, draft) { progress ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post { status = progress }
                    }
                }
                val invalidFiles = NexusProjectLifecycle.validateGeneratedFiles(generated)
                if (invalidFiles != null) throw IllegalStateException(invalidFiles)
                if (draft.kind == NexusProjectKind.WEBSITE) {
                    val previewIndex = withContext(Dispatchers.IO) {
                        val base = File(context.filesDir, "nexus-previews/${draft.id}-v${draft.version}").apply { mkdirs() }.canonicalFile
                        generated.forEach { source ->
                            val target = File(base, source.path).canonicalFile
                            require(target.path.startsWith(base.path + File.separator)) { "Preview path নিরাপদ নয়।" }
                            target.parentFile?.mkdirs()
                            target.writeText(source.content, Charsets.UTF_8)
                        }
                        iconBytes?.let { bytes ->
                            val icon = File(base, "assets/project-icon.png")
                            icon.parentFile?.mkdirs()
                            icon.writeBytes(bytes)
                            val html = File(base, "index.html")
                            if (html.isFile) html.writeText(html.readText().replace("<head>", """<head><link rel="icon" href="assets/project-icon.png">"""), Charsets.UTF_8)
                        }
                        File(base, "index.html")
                    }
                    if (!previewIndex.isFile) throw IllegalStateException("Website index.html পাওয়া যায়নি।")
                    websitePreviewFile = previewIndex
                    context.getSharedPreferences("nexus_project_preview", Context.MODE_PRIVATE).edit()
                        .putString("path", previewIndex.absolutePath).putString("name", draft.name).apply()
                    onWebsitePreviewReady(previewIndex)
                }
                files = generated
                spec = draft.copy(stage = NexusBuildStage.GENERATING)
                NexusProjectLifecycle.saveSnapshot(context, spec!!)
                status = if (draft.kind == NexusProjectKind.WEBSITE) "AI ${generated.size}টি source file তৈরি করেছে। Local preview প্রস্তুত; GitHub-এ পাঠাতে পারো।"
                    else "AI ${generated.size}টি source file তৈরি করেছে। এখন GitHub-এ পাঠানোর জন্য প্রস্তুত।"
            } catch (e: Exception) {
                spec = draft.copy(stage = NexusBuildStage.FAILED)
                NexusProjectLifecycle.saveSnapshot(context, spec!!)
                status = "AI source তৈরি হয়নি: ${e.message ?: "Provider error"}"
            } finally { busy = false }
        }
    }

    fun uploadAndBuild() {
        val current = spec ?: return
        val token = KeyVault.read(context, "GitHub")
        if (token.isBlank() || files.isEmpty()) { status = "প্রথমে AI source তৈরি করো এবং GitHub Token সংযোগ রাখো।"; return }
        busy = true
        status = "Private GitHub repository তৈরি হচ্ছে…"
        scope.launch {
            try {
                val uploadResult = withContext(Dispatchers.IO) {
                    val safeName = current.name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(35).ifBlank { "nexus-project" }
                    val repositoryName = "nexus-${safeName}-${current.id.take(6)}-v${current.version}"
                    val repository = GitHubTokenClient.createRepository(token, repositoryName, "NEXUS ${current.kind.label} • Test v${current.version}")
                    val fullName = repository.optString("full_name")
                    val branchName = repository.optString("default_branch", "main")
                    var lastCommit = ""
                    val ordered = files.sortedBy { if (it.path == ".github/workflows/android.yml") 1 else 0 }
                    iconBytes?.let { bytes ->
                        GitHubTokenClient.writeBinaryProjectFile(token, fullName, "assets/project-icon.png", bytes, "NEXUS: add project icon", branchName)
                        if (current.kind == NexusProjectKind.ANDROID_APP) {
                            GitHubTokenClient.writeBinaryProjectFile(token, fullName, "app/src/main/res/drawable/project_icon.png", bytes, "NEXUS: set Android launcher icon", branchName)
                        }
                    }
                    ordered.forEachIndexed { index, file ->
                        status = "GitHub-এ source upload হচ্ছে… ${index + 1}/${ordered.size}"
                        var content = file.content
                        if (file.path == "app/src/main/AndroidManifest.xml" && iconBytes != null) {
                            if (content.contains("android:icon=")) content = content.replace(Regex("""android:icon="[^"]*""""), """android:icon="@drawable/project_icon"""")
                            else content = content.replace("<application", """<application android:icon="@drawable/project_icon"""")
                        }
                        lastCommit = GitHubTokenClient.writeProjectFile(token, fullName, file.path, content, "NEXUS: add ${file.path}", branchName)
                    }
                    Triple(fullName, branchName, lastCommit)
                }
                repoUrl = "https://github.com/${uploadResult.first}"
                var updated = current.copy(repository = uploadResult.first, branch = uploadResult.second, stage = NexusBuildStage.UPLOADING)
                NexusProjectLifecycle.saveSnapshot(context, updated)
                spec = updated
                status = "Source ও নির্বাচিত আইকন আপলোড সম্পন্ন।"
                if (current.kind != NexusProjectKind.ANDROID_APP) {
                    status = if (current.kind == NexusProjectKind.WEBSITE)
                        "Website source GitHub-এ আপলোড হয়েছে। Preview/hosting deploy পরের সংযুক্ত ধাপ; এখনো live URL তৈরি হয়নি।"
                    else "Godot project source GitHub-এ আপলোড হয়েছে। Android export-এর জন্য Godot export templates প্রয়োজন; এখনো APK তৈরি হয়নি।"
                    return@launch
                }
                updated = NexusProjectLifecycle.updateStage(context, updated, NexusBuildStage.QUEUED)
                updated = NexusProjectLifecycle.updateStage(context, updated, NexusBuildStage.BUILDING)
                spec = updated
                var completedRun: org.json.JSONObject? = null
                for (attempt in 0 until 45) {
                    val run = withContext(Dispatchers.IO) {
                        GitHubTokenClient.latestWorkflowRunAny(token, uploadResult.first, uploadResult.second)
                    }
                    if (run != null && (uploadResult.third.isBlank() || run.optString("head_sha") == uploadResult.third)) {
                        val runStatus = run.optString("status")
                        val conclusion = run.optString("conclusion")
                        status = when (runStatus) {
                            "queued" -> "Build queue-তে অপেক্ষা করছে…"
                            "in_progress" -> "GitHub Actions-এ APK build হচ্ছে…"
                            "completed" -> "Build সম্পন্ন: ${conclusion.ifBlank { "ফলাফল যাচাই হচ্ছে" }}"
                            else -> "Build status: $runStatus"
                        }
                        if (runStatus == "completed") { completedRun = run; break }
                    } else status = "GitHub Actions workflow চালু হওয়ার অপেক্ষা…"
                    delay(4000)
                }
                val run = completedRun ?: throw IllegalStateException("Build এখনো শেষ হয়নি। Repository → Actions থেকে পরে আবার status দেখো।")
                if (run.optString("conclusion") != "success") throw IllegalStateException("GitHub Actions Build ব্যর্থ হয়েছে: ${run.optString("conclusion")}")
                val apk = withContext(Dispatchers.IO) {
                    GitHubTokenClient.downloadRunApk(token, uploadResult.first, run.optLong("id"), context.filesDir)
                }
                if (!apk.exists() || apk.length() < 1024) throw IllegalStateException("APK ফাইল যাচাই করা যায়নি।")
                updated = NexusProjectLifecycle.updateStage(context, updated, NexusBuildStage.TEST_READY)
                spec = updated
                apkFile = apk
                context.getSharedPreferences("nexus_project_artifact", Context.MODE_PRIVATE).edit()
                    .putString("path", apk.absolutePath).putString("name", current.name)
                    .putString("repository", uploadResult.first).putInt("version", current.version).apply()
                onArtifactReady(apk)
                status = "Test APK প্রস্তুত • ${apk.length() / 1024 / 1024} MB • Version ${current.version}। Final Release নয়।"
                repoUrl = run.optString("html_url").ifBlank { repoUrl }
            } catch (e: Exception) {
                status = "কাজটি সম্পন্ন হয়নি: ${e.message ?: "GitHub error"}"
                spec?.let { failed -> if (failed.stage != NexusBuildStage.TEST_READY) {
                    spec = failed.copy(stage = NexusBuildStage.FAILED)
                    NexusProjectLifecycle.saveSnapshot(context, spec!!)
                } }
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("NEXUS PROJECT BUILDER", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text("AI SOURCE • ICON • TEST BUILD", color = Color(0xFFB8AEC9), fontSize = 11.sp)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(Color(0xFF171126), RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Text("কী তৈরি করতে চাও?", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        FilterChip(selected = kind == NexusProjectKind.ANDROID_APP, onClick = { kind = NexusProjectKind.ANDROID_APP }, label = { Text("APK") }, leadingIcon = { Icon(Icons.Default.Android, null) })
                        FilterChip(selected = kind == NexusProjectKind.WEBSITE, onClick = { kind = NexusProjectKind.WEBSITE }, label = { Text("Website") }, leadingIcon = { Icon(Icons.Default.Code, null) })
                        FilterChip(selected = kind == NexusProjectKind.GODOT_GAME, onClick = { kind = NexusProjectKind.GODOT_GAME }, label = { Text("Game") }, leadingIcon = { Icon(Icons.Default.SportsEsports, null) })
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Project Name (English)") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = description, onValueChange = { description = it }, modifier = Modifier.fillMaxWidth(), label = { Text("কী কী কাজ করবে বিস্তারিত লেখো") }, minLines = 4)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(enabled = !busy, onClick = { iconPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Image, null); Spacer(Modifier.width(8.dp)); Text(if (iconBytes == null) "Project Icon নির্বাচন" else "আইকন: $iconName")
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(enabled = !busy && name.isNotBlank() && description.isNotBlank(), onClick = { makeProject() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9B6CFF))) {
                        Text(if (busy && spec?.stage == NexusBuildStage.GENERATING) "AI Source তৈরি হচ্ছে…" else "AI দিয়ে Source তৈরি করো")
                    }
                }
            }
            if (spec != null) {
                item {
                    Column(Modifier.fillMaxWidth().background(Color(0xFF171126), RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Text(spec!!.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("${spec!!.kind.label} • Test Version ${spec!!.version} • ${spec!!.stage.name}", color = Color(0xFFB8AEC9), fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color(0xFF9B6CFF))
                        Text(status, color = Color(0xFFB8AEC9), fontSize = 12.sp)
                        if (repoUrl.isNotBlank()) Text("GitHub Actions / Repository খুলুন", color = Color(0xFFB99AFF), modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))) }.padding(vertical = 8.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("AI Project Files (${files.size})", color = Color.White, fontWeight = FontWeight.SemiBold)
                        files.forEach { file -> Text("• ${file.path}", color = Color(0xFFB8AEC9), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }
                        if (files.isNotEmpty() && spec!!.stage in setOf(NexusBuildStage.GENERATING, NexusBuildStage.FAILED)) {
                            Spacer(Modifier.height(10.dp))
                            Button(enabled = !busy, onClick = { uploadAndBuild() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7046B8))) { Text(if (spec!!.kind == NexusProjectKind.ANDROID_APP) "GitHub-এ পাঠাও ও Test Build করো" else "GitHub-এ source upload করো") }
                        }
                        apkFile?.let { file ->
                            Spacer(Modifier.height(8.dp))
                            Text("Test APK: ${file.name} • ${file.length() / 1024 / 1024} MB", color = Color(0xFFB99AFF), fontWeight = FontWeight.Bold)
                            Text("পরীক্ষার জন্য প্রস্তুত। এটি Final Release নয়।", color = Color(0xFFB8AEC9), fontSize = 11.sp)
                        }
                        websitePreviewFile?.let { preview ->
                            Spacer(Modifier.height(8.dp))
                            Text("Website Local Preview প্রস্তুত", color = Color(0xFFB99AFF), fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { context.startActivity(Intent(context, NexusWebsitePreviewActivity::class.java).putExtra("index_path", preview.absolutePath)) })
                            Text("এটি ফোনের ভিতরের preview; এখনো public hosting নয়।", color = Color(0xFFB8AEC9), fontSize = 11.sp)
                        }
                        if (spec!!.stage == NexusBuildStage.TEST_READY || (spec!!.kind == NexusProjectKind.WEBSITE && websitePreviewFile != null)) {
                            OutlinedTextField(value = feedback, onValueChange = { feedback = it }, modifier = Modifier.fillMaxWidth(), label = { Text("পরীক্ষার Feedback") }, minLines = 2)
                            Button(enabled = feedback.isNotBlank() && !busy, onClick = {
                                val next = NexusProjectLifecycle.addFeedback(context, spec!!, feedback)
                                val revisedDescription = next.description + "\n\nপরবর্তী সংস্করণের feedback:\n" + feedback.trim()
                                spec = next.copy(description = revisedDescription)
                                description = revisedDescription
                                name = next.name
                                kind = next.kind
                                NexusProjectLifecycle.saveSnapshot(context, spec!!)
                                feedback = ""; files = emptyList(); apkFile = null; websitePreviewFile = null
                                context.getSharedPreferences("nexus_project_artifact", Context.MODE_PRIVATE).edit().remove("path").apply()
                                context.getSharedPreferences("nexus_project_preview", Context.MODE_PRIVATE).edit().remove("path").apply()
                                onArtifactsCleared()
                                status = "Feedback সংরক্ষিত। Version ${spec!!.version}-এর জন্য নতুন AI source তৈরি করো।"
                            }, modifier = Modifier.fillMaxWidth()) { Text("Feedback পাঠাও • নতুন Test Version") }
                            if (spec!!.stage == NexusBuildStage.TEST_READY) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    spec = NexusProjectLifecycle.requestFinalBuild(context, spec!!)
                                    status = "Final Build অনুরোধ সংরক্ষিত হয়েছে। Release signing ও release workflow এখনো আলাদা কাজ।"
                                }, modifier = Modifier.fillMaxWidth()) { Text("Final Build অনুরোধ") }
                            }
                        }
                    }
                }
            }
        }
    }
}

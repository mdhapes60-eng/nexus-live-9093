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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
    var name by remember { mutableStateOf("NEXUS Project " + UUID.randomUUID().toString().take(6)) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }
    var kind by remember(initialKind) { mutableStateOf(initialKind) }
    var spec by remember { mutableStateOf<NexusProjectSpec?>(null) }
    var files by remember { mutableStateOf<List<NexusGeneratedFile>>(emptyList()) }
    var status by remember { mutableStateOf("প্রজেক্টের ধরন, নাম ও কাজের বিবরণ দিয়ে শুরু করো।") }
    var busy by remember { mutableStateOf(false) }
    var autoUploadAfterGenerate by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var iconBytes by remember { mutableStateOf<ByteArray?>(null) }
    var iconName by remember { mutableStateOf("") }
    var apkFile by remember { mutableStateOf<File?>(null) }
    var websitePreviewFile by remember { mutableStateOf<File?>(null) }
    var showCode by remember { mutableStateOf(false) }
    var selectedFileIndex by remember { mutableIntStateOf(0) }
    var revisionPending by remember { mutableStateOf(false) }
    var lastDescription by remember { mutableStateOf(initialDescription) }
    LaunchedEffect(initialDescription) {
        if (initialDescription != lastDescription) {
            lastDescription = initialDescription
            revisionPending = true
            status = "আগের project-এর নতুন নির্দেশনা পাওয়া গেছে। কোড আপডেট করতে প্রস্তুত।"
        }
    }
    val htmlDownload = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        val html = files.firstOrNull { it.path.equals("index.html", true) }
        if (uri != null && html != null) {
            try {
                var standalone = html.content
                files.firstOrNull { it.path.equals("style.css", true) }?.let { css ->
                    standalone = standalone.replace(Regex("""<link[^>]*href=["']style\.css["'][^>]*>""", RegexOption.IGNORE_CASE), "<style>\n${css.content}\n</style>")
                }
                files.firstOrNull { it.path.equals("app.js", true) }?.let { js ->
                    standalone = standalone.replace(Regex("""<script[^>]*src=["']app\.js["'][^>]*></script>""", RegexOption.IGNORE_CASE), "<script>\n${js.content}\n</script>")
                }
                context.contentResolver.openOutputStream(uri)?.use { it.write(standalone.toByteArray(Charsets.UTF_8)) }
                status = "সম্পূর্ণ standalone HTML সংরক্ষণ হয়েছে।"
            } catch (e: Exception) { status = "HTML সংরক্ষণ হয়নি: ${e.message}" }
        }
    }
    val apkDownload = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { uri ->
        val apk = apkFile
        if (uri != null && apk != null && apk.isFile) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { output -> apk.inputStream().use { it.copyTo(output) } }
                status = "APK ডাউনলোড/সংরক্ষণ হয়েছে।"
            } catch (e: Exception) { status = "APK সংরক্ষণ হয়নি: ${e.message}" }
        }
    }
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
        val previousFiles = files
        val existing = spec?.takeIf { it.name == name.trim() && it.kind == kind }
        val draft = when {
            existing == null -> NexusProjectSpec(UUID.randomUUID().toString(), name.trim(), kind, description.trim())
            existing.stage == NexusBuildStage.DRAFT -> existing.copy(description = description.trim())
            else -> existing.copy(description = description.trim(), version = existing.version + 1, stage = NexusBuildStage.DRAFT, finalBuild = false)
        }
        val invalid = draft.validate()
        if (invalid != null) { status = invalid; return }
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
        revisionPending = false
        spec = NexusProjectLifecycle.updateStage(context, draft, NexusBuildStage.GENERATING)
        status = "AI source generation শুরু হচ্ছে…"
        scope.launch {
            try {
                val generated = withContext(Dispatchers.IO) {
                    NexusProjectAiGenerator.generate(context, draft, previousFiles) { progress ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post { status = progress }
                    }
                }
                val invalidFiles = NexusProjectLifecycle.validateGeneratedFiles(generated)
                if (invalidFiles != null) throw IllegalStateException(invalidFiles)
                if (draft.kind == NexusProjectKind.WEBSITE || draft.kind == NexusProjectKind.HTML_GAME) {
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
                    val fullName: String
                    val branchName: String
                    if (!current.repository.isNullOrBlank()) {
                        fullName = current.repository
                        branchName = current.branch.ifBlank { "main" }
                        status = "আগের GitHub project-এ Version ${current.version} আপডেট হচ্ছে…"
                    } else {
                        val safeName = current.name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(35).ifBlank { "nexus-project" }
                        val repositoryName = "nexus-${safeName}-${current.id.take(6)}-v${current.version}"
                        val repository = GitHubTokenClient.createRepository(token, repositoryName, "NEXUS ${current.kind.label} • Test v${current.version}")
                        fullName = repository.optString("full_name")
                        branchName = repository.optString("default_branch", "main")
                    }
                    var lastCommit = ""
                    val sourceFiles = if (current.kind == NexusProjectKind.HTML_GAME) {
                        val wrapper = NexusProjectScaffold.androidGameWrapper(current)
                        val assets = files.filter { it.path != "README.md" }.map { file ->
                            NexusGeneratedFile("app/src/main/assets/" + file.path, file.content)
                        }
                        files + wrapper + assets
                    } else files
                    val ordered = sourceFiles.sortedBy { if (it.path == ".github/workflows/android.yml") 1 else 0 }
                    iconBytes?.let { bytes ->
                        GitHubTokenClient.writeBinaryProjectFile(token, fullName, "assets/project-icon.png", bytes, "NEXUS: add project icon", branchName)
                        if (current.kind == NexusProjectKind.ANDROID_APP || current.kind == NexusProjectKind.HTML_GAME) {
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
                if (current.kind == NexusProjectKind.WEBSITE || current.kind == NexusProjectKind.GODOT_GAME) {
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

    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Color(0xFF171126), RoundedCornerShape(18.dp)).padding(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("NEXUS • PROJECT ACTION", color = Color(0xFFB99AFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("তোমার আইডিয়া থেকে সরাসরি Build", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(kind.label, color = Color(0xFFB8AEC9), fontSize = 10.sp)
        }
        Spacer(Modifier.height(7.dp))
        Text(description, color = Color(0xFFB8AEC9), fontSize = 11.sp, maxLines = 3)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = kind == NexusProjectKind.ANDROID_APP, onClick = { if (!busy) kind = NexusProjectKind.ANDROID_APP }, enabled = !busy, label = { Text("APK") })
            FilterChip(selected = kind == NexusProjectKind.WEBSITE, onClick = { if (!busy) kind = NexusProjectKind.WEBSITE }, enabled = !busy, label = { Text("Website") })
            FilterChip(selected = kind == NexusProjectKind.HTML_GAME, onClick = { if (!busy) kind = NexusProjectKind.HTML_GAME }, enabled = !busy, label = { Text("Game • APK") })
        }
        OutlinedButton(enabled = !busy, onClick = { iconPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Image, null); Spacer(Modifier.width(7.dp)); Text(if (iconBytes == null) "ঐচ্ছিক: App Icon যোগ করো" else "আইকন: $iconName")
        }
        Spacer(Modifier.height(7.dp))
        Button(
            enabled = !busy && description.isNotBlank() && (files.isEmpty() || revisionPending),
            onClick = { autoUploadAfterGenerate = false; makeProject() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D5BE8))
        ) {
            Text(when {
                busy && spec?.stage == NexusBuildStage.GENERATING -> "AI Source তৈরি হচ্ছে…"
                busy -> "কাজ চলছে…"
                revisionPending -> "আগের project-এর কোড আপডেট করো"
                kind == NexusProjectKind.ANDROID_APP -> "কোড তৈরি করো"
                kind == NexusProjectKind.WEBSITE -> "Website কোড তৈরি করো"
                kind == NexusProjectKind.HTML_GAME -> "Game কোড তৈরি করো"
                else -> "Godot Source তৈরি করো"
            })
        }
        if (busy) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color(0xFF9B6CFF))
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(status, color = Color(0xFFB8AEC9), fontSize = 11.sp)
        }
        if (files.isNotEmpty()) {
            val selectedFile = files.getOrNull(selectedFileIndex.coerceIn(0, files.lastIndex))
            Column(Modifier.fillMaxWidth().padding(top = 9.dp).background(Color(0xFF100B1C), RoundedCornerShape(14.dp)).padding(10.dp)) {
                Row(Modifier.fillMaxWidth().clickable { showCode = !showCode }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("▶ 🖥️ তৈরি করা অ্যাপ/গেমের কোড (ট্যাপ করে দেখুন)", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("${files.size}টি source file • ${kind.label}", color = Color(0xFFB8AEC9), fontSize = 10.sp)
                    }
                    Text(if (showCode) "▲" else "▼", color = Color(0xFFB99AFF))
                }
                if (showCode && selectedFile != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        files.forEachIndexed { index, file ->
                            FilterChip(selected = selectedFileIndex == index, onClick = { selectedFileIndex = index }, label = { Text(file.path.substringAfterLast('/'), fontSize = 9.sp) })
                        }
                    }
                    Text(selectedFile.path, color = Color(0xFFB99AFF), fontSize = 10.sp)
                    Text(selectedFile.content, color = Color(0xFFE5DDF2), fontSize = 10.sp, modifier = Modifier.fillMaxWidth().heightIn(max = 210.dp).verticalScroll(rememberScrollState()).background(Color(0xFF090610), RoundedCornerShape(8.dp)).padding(8.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (websitePreviewFile != null) OutlinedButton(onClick = { context.startActivity(Intent(context, NexusWebsitePreviewActivity::class.java).putExtra("index_path", websitePreviewFile!!.absolutePath)) }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)) { Text("▶ ফুল-স্ক্রিন", fontSize = 10.sp) }
                    if (files.any { it.path.equals("index.html", true) }) OutlinedButton(onClick = { htmlDownload.launch("${name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.html") }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)) { Text("⬇ HTML", fontSize = 10.sp) }
                    if (kind == NexusProjectKind.ANDROID_APP || kind == NexusProjectKind.HTML_GAME) Button(enabled = !busy, onClick = { uploadAndBuild() }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D5BE8))) { Text("⚡ APK", fontSize = 10.sp) }
                    OutlinedButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val allCode = files.joinToString("\n\n") { "// ${it.path}\n${it.content}" }
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NEXUS Project", allCode))
                        status = "সব source code কপি হয়েছে।"
                    }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)) { Text("📋 কপি", fontSize = 10.sp) }
                }
            }
        }
        if (repoUrl.isNotBlank()) {
            Text("GitHub Repository খুলুন", color = Color(0xFFB99AFF), modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))) }.padding(vertical = 5.dp), fontSize = 11.sp)
        }
        apkFile?.let { file ->
            Text("Test APK প্রস্তুত • ${file.length() / 1024 / 1024} MB", color = Color(0xFFB99AFF), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ইনস্টল করে পরীক্ষা করো।", color = Color(0xFFB8AEC9), fontSize = 11.sp)
                OutlinedButton(onClick = { apkDownload.launch("${name.replace(Regex("[^A-Za-z0-9_-]"), "_")}-v${spec?.version ?: 1}.apk") }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)) { Text("⬇ APK ডাউনলোড", fontSize = 10.sp) }
            }
        }
        websitePreviewFile?.let { preview ->
            Text("Website Preview প্রস্তুত", color = Color(0xFFB99AFF), modifier = Modifier.clickable { context.startActivity(Intent(context, NexusWebsitePreviewActivity::class.java).putExtra("index_path", preview.absolutePath)) }.padding(vertical = 5.dp), fontSize = 11.sp)
        }
        if (spec?.stage == NexusBuildStage.TEST_READY || (kind == NexusProjectKind.WEBSITE && websitePreviewFile != null)) {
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
                status = "Feedback সংরক্ষিত। আবার APK বিল্ডিং চাপলে নতুন Version তৈরি হবে।"
            }, modifier = Modifier.fillMaxWidth()) { Text("Feedback পাঠাও • নতুন Version") }
        }
    }
}

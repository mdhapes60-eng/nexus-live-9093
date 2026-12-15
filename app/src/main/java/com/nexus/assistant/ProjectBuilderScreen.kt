package com.nexus.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Code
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun ProjectBuilderScreen(context: Context, initialKind: NexusProjectKind = NexusProjectKind.ANDROID_APP, initialDescription: String = "") {
    var name by remember { mutableStateOf("") }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }
    var kind by remember(initialKind) { mutableStateOf(initialKind) }
    var spec by remember { mutableStateOf<NexusProjectSpec?>(null) }
    var files by remember { mutableStateOf<List<NexusGeneratedFile>>(emptyList()) }
    var status by remember { mutableStateOf("প্রজেক্টের ধরন, নাম ও কাজের বিবরণ দিয়ে শুরু করো।") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("NEXUS PROJECT BUILDER", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            Text("APK • WEBSITE • GAME", color = Color(0xFFB8AEC9), fontSize = 11.sp)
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
                    Spacer(Modifier.height(12.dp))
                    Button(enabled = !busy && name.isNotBlank() && description.isNotBlank(), onClick = {
                        val draft = NexusProjectSpec(UUID.randomUUID().toString(), name.trim(), kind, description.trim())
                        val invalid = draft.validate()
                        if (invalid != null) { status = invalid; return@Button }
                        val starter = NexusProjectScaffold.starterFiles(draft)
                        val fileError = NexusProjectLifecycle.validateGeneratedFiles(starter)
                        if (fileError != null) { status = fileError; return@Button }
                        spec = draft
                        files = starter
                        repoUrl = ""
                        NexusProjectLifecycle.saveSnapshot(context, draft)
                        status = "Starter project প্রস্তুত • ${starter.size}টি ফাইল। এটি এখন প্রাথমিক template; তোমার নির্দেশ অনুযায়ী পূর্ণ AI source generation পরের ধাপ।"
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9B6CFF))) {
                        Text("প্রজেক্ট তৈরি করো")
                    }
                }
            }
            if (spec != null) {
                item {
                    Column(Modifier.fillMaxWidth().background(Color(0xFF171126), RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Text(spec!!.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("${spec!!.kind.label} • Test Version ${spec!!.version} • ${spec!!.stage.name}", color = Color(0xFFB8AEC9), fontSize = 11.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(status, color = Color(0xFFB8AEC9), fontSize = 12.sp)
                        if (repoUrl.isNotBlank()) {
                            Text("GitHub Repository খুলুন", color = Color(0xFFB99AFF), modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))) }.padding(vertical = 8.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Project Files (${files.size})", color = Color.White, fontWeight = FontWeight.SemiBold)
                        files.forEach { file ->
                            Text("• ${file.path}", color = Color(0xFFB8AEC9), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(enabled = !busy, onClick = {
                            val token = KeyVault.read(context, "GitHub")
                            if (token.isBlank()) {
                                status = "আগে Settings → GitHub থেকে Token Connect করো।"
                                return@Button
                            }
                            val current = spec ?: return@Button
                            busy = true
                            status = "GitHub repository তৈরি হচ্ছে…"
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        val safeName = current.name.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(35).ifBlank { "nexus-project" }
                                        val repositoryName = "nexus-${safeName}-${current.id.take(6)}"
                                        val repository = GitHubTokenClient.createRepository(token, repositoryName, "Created with NEXUS • ${current.kind.label}")
                                        val fullName = repository.optString("full_name")
                                        val branchName = repository.optString("default_branch", "main")
                                        val uploading = current.copy(repository = fullName, branch = branchName, stage = NexusBuildStage.UPLOADING)
                                        var count = 0
                                        for (file in files) {
                                            GitHubTokenClient.writeProjectFile(token, fullName, file.path, file.content, "NEXUS: add ${file.path}", branchName)
                                            count++
                                        }
                                        Pair(uploading, Pair(fullName, count))
                                    }
                                    spec = result.first
                                    NexusProjectLifecycle.saveSnapshot(context, result.first)
                                    repoUrl = "https://github.com/${result.second.first}"
                                    status = "GitHub-এ ${result.second.second}টি ফাইল আপলোড হয়েছে। Repository তৈরি হয়েছে।"
                                    if (current.kind == NexusProjectKind.ANDROID_APP) {
                                        val run = withContext(Dispatchers.IO) { GitHubTokenClient.latestWorkflowRun(token, result.second.first, result.first.branch) }
                                        if (run != null) {
                                            val url = run.optString("html_url")
                                            status = "Android Test Build workflow পাওয়া গেছে: ${run.optString("status")} • ${run.optString("conclusion", "চলমান")}"
                                            if (url.isNotBlank()) repoUrl = url
                                        } else {
                                            status = "ফাইল আপলোড সম্পন্ন। GitHub Actions workflow শুরু হতে কিছু সময় লাগতে পারে; Repository থেকে Actions দেখো।"
                                        }
                                    } else {
                                        status = "ফাইল আপলোড সম্পন্ন। এই Website/Game starter এখনো স্বয়ংক্রিয় hosting/export করে না।"
                                    }
                                } catch (e: Exception) {
                                    status = "কাজটি সম্পন্ন হয়নি: ${e.message ?: "GitHub error"}"
                                } finally { busy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7046B8))) {
                            Text(if (busy) "কাজ চলছে…" else "GitHub-এ পাঠাও")
                        }
                        if (spec!!.stage == NexusBuildStage.TEST_READY) {
                            OutlinedTextField(value = feedback, onValueChange = { feedback = it }, modifier = Modifier.fillMaxWidth(), label = { Text("পরীক্ষার Feedback") }, minLines = 2)
                            Button(enabled = feedback.isNotBlank(), onClick = {
                                spec = NexusProjectLifecycle.addFeedback(context, spec!!, feedback)
                                feedback = ""
                                files = NexusProjectScaffold.starterFiles(spec!!)
                                status = "Feedback সংরক্ষিত। নতুন Test Version ${spec!!.version} তৈরি করার জন্য Draft প্রস্তুত।"
                            }, modifier = Modifier.fillMaxWidth()) { Text("Feedback পাঠাও • নতুন Test Version") }
                            OutlinedButton(onClick = {
                                spec = NexusProjectLifecycle.requestFinalBuild(context, spec!!)
                                status = "Final Build অনুরোধ সংরক্ষিত হয়েছে। Release workflow এখনো আলাদাভাবে যুক্ত করতে হবে।"
                            }, modifier = Modifier.fillMaxWidth()) { Text("Final Build অনুরোধ") }
                        }
                    }
                }
            }
        }
    }
}

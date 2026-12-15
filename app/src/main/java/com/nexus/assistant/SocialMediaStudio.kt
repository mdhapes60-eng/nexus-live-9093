package com.nexus.assistant

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SocialInk = Color(0xFF0B0716)
private val SocialPanel = Color(0xFF171126)
private val SocialViolet = Color(0xFF9B6CFF)
private val SocialMuted = Color(0xFFB8AEC9)

private enum class NexusSocialPlatform(val label: String, val packageName: String, val hint: String) {
    FACEBOOK("Facebook", "com.facebook.katana", "Reels / ভিডিও পোস্ট"),
    TIKTOK("TikTok", "com.zhiliaoapp.musically", "Short video"),
    YOUTUBE("YouTube", "com.google.android.youtube", "Shorts / ভিডিও")
}

@Composable
fun SocialMediaStudioScreen(context: Context, onBack: () -> Unit) {
    var platform by remember { mutableStateOf(NexusSocialPlatform.FACEBOOK) }
    var topic by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var tone by remember { mutableStateOf("আকর্ষণীয়") }
    var language by remember { mutableStateOf("বাংলা") }
    var title by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    var hashtags by remember { mutableStateOf("") }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var videoName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("ভিডিওর বিষয় লিখে ক্যাপশন তৈরি করো।") }
    var generating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            videoUri = uri
            videoName = try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && column >= 0) cursor.getString(column) else "নির্বাচিত ভিডিও"
                } ?: "নির্বাচিত ভিডিও"
            } catch (_: Exception) { "নির্বাচিত ভিডিও" }
            status = "ভিডিও নির্বাচন করা হয়েছে। এখন ক্যাপশন তৈরি বা শেয়ার করতে পারো।"
        }
    }

    fun makeContent() {
        val cleanTopic = topic.trim()
        if (cleanTopic.isBlank()) {
            status = "ভিডিওর বিষয় বা টপিক লিখতে হবে।"
            return
        }
        val cleanDetails = details.trim()
        val hook = when (tone) {
            "পেশাদার" -> "নতুন একটি বিষয় তুলে ধরছি: "
            "মজার" -> "শেষ পর্যন্ত দেখো—মজাটা এখানেই! "
            "আবেগময়" -> "কিছু মুহূর্ত সত্যিই মনে থেকে যায়। "
            "শিক্ষামূলক" -> "আজকের ভিডিও থেকে একটি নতুন বিষয় শিখে নাও: "
            else -> "এই ভিডিওটি মিস কোরো না! "
        }
        title = cleanTopic.take(90)
        caption = buildString {
            if (language != "English") append(hook)
            append(cleanTopic)
            if (cleanDetails.isNotBlank()) {
                append("\n\n")
                append(cleanDetails)
            }
            append(if (language == "English") "\n\nTell us what you think in the comments!" else "\n\nতোমার মতামত কমেন্টে জানাও!")
        }
        val tokens = Regex("[\\p{L}\\p{N}]+").findAll(cleanTopic.lowercase(Locale.ROOT))
            .map { it.value }.filter { it.length > 1 }.distinct().take(4).toList()
        val platformTags = when (platform) {
            NexusSocialPlatform.FACEBOOK -> listOf("#FacebookReels", "#BanglaVideo", "#ReelsBangladesh")
            NexusSocialPlatform.TIKTOK -> listOf("#TikTokBangladesh", "#BanglaTikTok", "#ForYou")
            NexusSocialPlatform.YOUTUBE -> listOf("#YouTubeShorts", "#BanglaYouTube", "#Shorts")
        }
        hashtags = (tokens.map { "#$it" } + platformTags).distinct().joinToString(" ")
        status = "${platform.label}-এর জন্য ক্যাপশন, টাইটেল ও হ্যাশট্যাগ তৈরি হয়েছে।"
        context.getSharedPreferences("nexus_social_drafts", Context.MODE_PRIVATE).edit()
            .putString("platform", platform.name).putString("topic", topic).putString("details", details)
            .putString("tone", tone).putString("language", language).putString("title", title)
            .putString("caption", caption).putString("hashtags", hashtags).apply()
    }

    fun makeAiContent() {
        val cleanTopic = topic.trim()
        if (cleanTopic.isBlank()) {
            status = "ভিডিওর বিষয় বা টপিক লিখতে হবে।"
            return
        }
        val provider = context.getSharedPreferences("nexus_settings", 0).getString("provider", "Auto") ?: "Auto"
        val prompt = """
            তুমি একজন অভিজ্ঞ বাংলা Social Media Content Strategist।
            প্ল্যাটফর্ম: ${platform.label}
            ভিডিওর বিষয়: ${cleanTopic}
            বিস্তারিত: ${details.trim().ifBlank { "দেওয়া হয়নি" }}
            ভাষা: ${language}
            টোন: ${tone}
            ${platform.label}-এর জন্য স্বাভাবিক, আকর্ষণীয় ও প্রাসঙ্গিক কনটেন্ট তৈরি করো।
            অতিরঞ্জিত বা মিথ্যা দাবি করবে না। অপ্রাসঙ্গিক ট্রেন্ডিং হ্যাশট্যাগ দেবে না।
            ঠিক এই ফরম্যাটে উত্তর দাও:
            TITLE: একটি সংক্ষিপ্ত টাইটেল
            CAPTION: পোস্টের জন্য সম্পূর্ণ ক্যাপশন
            HASHTAGS: ৫ থেকে ৮টি প্রাসঙ্গিক হ্যাশট্যাগ
        """.trimIndent()
        generating = true
        status = "সংযুক্ত AI Provider দিয়ে ক্যাপশন তৈরি হচ্ছে…"
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { AiClient.ask(context, provider, prompt) }
                val match = Regex("(?is)TITLE\\s*:\\s*(.*?)\\s*CAPTION\\s*:\\s*(.*?)\\s*HASHTAGS\\s*:\\s*(.*)").find(raw)
                if (match != null) {
                    title = match.groupValues[1].trim().take(120)
                    caption = match.groupValues[2].trim()
                    hashtags = match.groupValues[3].trim().lineSequence().joinToString(" ") { it.trim() }
                } else {
                    title = topic.trim().take(90)
                    caption = raw.trim()
                    hashtags = Regex("[\\p{L}\\p{N}]+").findAll(topic.lowercase(Locale.ROOT))
                        .map { "#${it.value}" }.distinct().take(5).joinToString(" ")
                }
                context.getSharedPreferences("nexus_social_drafts", Context.MODE_PRIVATE).edit()
                    .putString("platform", platform.name).putString("topic", topic).putString("details", details)
                    .putString("tone", tone).putString("language", language).putString("title", title)
                    .putString("caption", caption).putString("hashtags", hashtags).apply()
                status = "${platform.label}-এর জন্য AI কনটেন্ট তৈরি হয়েছে।"
            } catch (e: Exception) {
                makeContent()
                status = "AI Provider পাওয়া যায়নি; স্থানীয় টেমপ্লেট দিয়ে খসড়া তৈরি হয়েছে। ${e.message ?: ""}".trim()
            } finally {
                generating = false
            }
        }
    }

    fun copyText(value: String, label: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        status = "$label কপি হয়েছে।"
    }

    fun shareVideo() {
        val uri = videoUri
        if (uri == null) {
            status = "প্রথমে ভিডিও নির্বাচন করো।"
            return
        }
        val fullText = listOf(title, caption, hashtags).filter { it.isNotBlank() }.joinToString("\n\n")
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, fullText)
            clipData = ClipData.newUri(context.contentResolver, "NEXUS video", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            val installed = try {
                context.packageManager.getPackageInfo(platform.packageName, 0)
                true
            } catch (_: Exception) { false }
            if (installed) {
                shareIntent.setPackage(platform.packageName)
                context.startActivity(shareIntent)
                status = "${platform.label} শেয়ার স্ক্রিন খোলা হয়েছে। প্রকাশের আগে অ্যাপে নিজে যাচাই ও Confirm করো।"
            } else {
                context.startActivity(Intent.createChooser(shareIntent, "${platform.label}-এ ভিডিও শেয়ার করো"))
                status = "নির্বাচিত অ্যাপ পাওয়া যায়নি। Android Share menu থেকে গন্তব্য বেছে নাও।"
            }
        } catch (_: Exception) {
            try {
                context.startActivity(Intent.createChooser(shareIntent, "ভিডিও শেয়ার করো"))
                status = "Android Share menu খোলা হয়েছে। পোস্ট নিজে Confirm করতে হবে।"
            } catch (e: Exception) {
                status = "শেয়ার করা যায়নি: ${e.message ?: "সমর্থিত অ্যাপ পাওয়া যায়নি"}"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(SocialInk)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "ফিরে যাও", tint = SocialViolet) }
            Column(Modifier.weight(1f)) {
                Text("SOCIAL MEDIA STUDIO", color = Color.White, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                Text("ভিডিও • ক্যাপশন • টপিক • হ্যাশট্যাগ", color = SocialMuted, fontSize = 11.sp)
            }
            Icon(Icons.Default.VideoLibrary, null, tint = SocialViolet, modifier = Modifier.size(27.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text("প্ল্যাটফর্ম নির্বাচন", color = Color.White, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NexusSocialPlatform.values().forEach { item ->
                    FilterChip(selected = platform == item, onClick = { platform = item; hashtags = "" }, label = { Text(item.label, fontSize = 11.sp) })
                }
            }
            Text(platform.hint, color = SocialMuted, fontSize = 11.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = topic, onValueChange = { topic = it }, modifier = Modifier.fillMaxWidth(), label = { Text("ভিডিওর টপিক / বিষয়") }, placeholder = { Text("যেমন: বাংলাদেশের গ্রামের সৌন্দর্য") }, singleLine = true)
            OutlinedTextField(value = details, onValueChange = { details = it }, modifier = Modifier.fillMaxWidth(), label = { Text("ভিডিও সম্পর্কে বিস্তারিত (ঐচ্ছিক)") }, minLines = 2)
            Spacer(Modifier.height(8.dp))
            Text("ক্যাপশনের ধরন", color = Color.White, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("আকর্ষণীয়", "পেশাদার", "মজার", "আবেগময়", "শিক্ষামূলক").forEach { item ->
                    FilterChip(selected = tone == item, onClick = { tone = item }, label = { Text(item, fontSize = 10.sp) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ভাষা", color = Color.White, modifier = Modifier.weight(1f))
                FilterChip(selected = language == "বাংলা", onClick = { language = "বাংলা" }, label = { Text("বাংলা") })
                Spacer(Modifier.width(6.dp))
                FilterChip(selected = language == "English", onClick = { language = "English" }, label = { Text("English") })
            }
            Button(enabled = !generating, onClick = { makeAiContent() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = SocialViolet)) {
                Text(if (generating) "AI তৈরি করছে…" else "✨ AI দিয়ে ক্যাপশন ও হ্যাশট্যাগ তৈরি করো")
            }
            if (caption.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("ভিডিও টাইটেল") }, singleLine = true)
                OutlinedTextField(value = caption, onValueChange = { caption = it }, modifier = Modifier.fillMaxWidth(), label = { Text("ক্যাপশন / বিবরণ") }, minLines = 4)
                OutlinedTextField(value = hashtags, onValueChange = { hashtags = it }, modifier = Modifier.fillMaxWidth(), label = { Text("হ্যাশট্যাগ") }, minLines = 2)
                OutlinedButton(onClick = { copyText(listOf(title, caption, hashtags).filter { it.isNotBlank() }.joinToString("\n\n"), "Social Caption") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(7.dp)); Text("সব লেখা কপি করো")
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.VideoLibrary, null); Spacer(Modifier.width(7.dp))
                Text(if (videoUri == null) "ফোন থেকে ভিডিও নির্বাচন করো" else "ভিডিও: $videoName")
            }
            Button(enabled = videoUri != null, onClick = { shareVideo() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5D3C96))) {
                Text("${platform.label}-এ শেয়ার / আপলোড স্ক্রিন খোলো")
            }
            Text("নোট: এই সংস্করণে ভিডিওটি নির্বাচিত অ্যাপে Share handoff হবে। অ্যাপের নিজস্ব Publish/Upload বোতাম ও চূড়ান্ত অনুমতি তোমাকেই দিতে হবে। সরাসরি API publishing-এর জন্য আলাদা OAuth, প্ল্যাটফর্ম অনুমোদন ও নিরাপদ backend সংযোগ প্রয়োজন।", color = SocialMuted, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(vertical = 10.dp))
            Text(status, color = SocialViolet, fontSize = 12.sp, modifier = Modifier.padding(bottom = 20.dp))
        }
    }
}

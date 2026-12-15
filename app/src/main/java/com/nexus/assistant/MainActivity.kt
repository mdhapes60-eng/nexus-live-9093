package com.nexus.assistant

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private val Ink=Color(0xFF0B0716); private val Panel=Color(0xFF171126); private val Violet=Color(0xFF9B6CFF); private val Muted=Color(0xFFB8AEC9)
class MainActivity:ComponentActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{NexusApp(this)}}}

@Composable fun NexusApp(context:Context){
 var selected by remember{mutableIntStateOf(0)}
 var builderKind by remember{mutableStateOf(NexusProjectKind.ANDROID_APP)}
 var builderDescription by remember{mutableStateOf("")}
 var latestApkPath by remember{mutableStateOf(context.getSharedPreferences("nexus_project_artifact",0).getString("path","").orEmpty())}
 var latestPreviewPath by remember{mutableStateOf(context.getSharedPreferences("nexus_project_preview",0).getString("path","").orEmpty())}
 var activeChatId by remember{mutableStateOf(loadSessions(context).firstOrNull()?.id ?: newSession().id)}
 val tabs=listOf("Home","Chat","Voice","History","Settings")
 MaterialTheme(colorScheme=darkColorScheme(background=Ink,surface=Panel,primary=Violet,onBackground=Color.White,onSurface=Color.White)){
  Scaffold(containerColor=Ink,bottomBar={NavigationBar(containerColor=Panel){val icons=listOf(Icons.Default.Home,Icons.Default.Chat,Icons.Default.Mic,Icons.Default.History,Icons.Default.Settings)
   tabs.forEachIndexed{i,label->NavigationBarItem(selected=selected==i || (i==0 && selected==5),onClick={selected=i},icon={Icon(icons[i],label)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Violet,selectedTextColor=Color.White,indicatorColor=Violet.copy(alpha=.18f),unselectedIconColor=Muted))}}}){padding->
   Box(Modifier.fillMaxSize().padding(padding)){when(selected){0->HomeScreen({selected=1},{selected=2},{selected=1},{selected=5});1->ChatScreen(context,activeChatId,latestApkPath,latestPreviewPath,onOpenPreview={context.startActivity(Intent(context,NexusWebsitePreviewActivity::class.java).putExtra("index_path",latestPreviewPath))},onInstallLatest={val file=File(latestApkPath);if(file.exists()){val uri=FileProvider.getUriForFile(context,context.packageName+".files",file);val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK);context.startActivity(intent)}},onBuildProject={kind,description->builderKind=kind;builderDescription=description;selected=1},onArtifactReady={latestApkPath=it.absolutePath},onWebsitePreviewReady={latestPreviewPath=it.absolutePath},onArtifactsCleared={latestApkPath="";latestPreviewPath=""}){val s=newSession();val all=loadSessions(context).toMutableList();all.add(0,s);saveSessions(context,all);activeChatId=s.id};2->VoiceScreen(context);3->HistoryScreen(context){id->activeChatId=id;selected=1};4->SettingsScreen(context);5->SocialMediaStudioScreen(context){selected=0};else->HomeScreen({selected=1},{selected=2},{selected=1},{selected=5})}}
  }
 }
}
@Composable private fun Header(subtitle:String){Column(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=18.dp)){Text("NEXUS",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.Black,letterSpacing=3.sp);Text(subtitle,color=Muted,fontSize=12.sp)}}
@Composable private fun HomeScreen(onChat:()->Unit,onVoice:()->Unit,onBuilder:()->Unit,onSocialMedia:()->Unit){LazyColumn(Modifier.fillMaxSize()){
 item{Header("YOUR PERSONAL AI UNIVERSE")}
 item{Box(Modifier.fillMaxWidth().padding(18.dp).height(220.dp).background(Brush.linearGradient(listOf(Color(0xFF28164D),Color(0xFF100C20))),RoundedCornerShape(28.dp)),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Box(Modifier.size(104.dp).background(Brush.radialGradient(listOf(Violet,Color(0xFF4A238A),Color.Transparent)),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.AllInclusive,null,tint=Color.White,modifier=Modifier.size(58.dp))};Spacer(Modifier.height(12.dp));Text("তোমার কথা শুনছি",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold);Text("কী করতে হবে বলো",color=Muted,fontSize=13.sp)}}}
 item{FeatureCard("Live Voice","স্বাভাবিক বাংলায় কথা বলো",Icons.Default.Mic,onVoice)}
 item{FeatureCard("AI Chat","লেখো, প্রশ্ন করো, কাজ দাও",Icons.Default.Chat,onChat)}
 item{FeatureCard("Creative Studio","ছবি, ভিডিও, লেখা ও কোডের কাজ",Icons.Default.AutoAwesome,onChat)}
 item{FeatureCard("Development Studio","Android App, Website, Game ও APK তৈরি",Icons.Default.Build,onBuilder)}
  item{FeatureCard("Social Media Studio","Facebook, TikTok ও YouTube ভিডিওর ক্যাপশন, টপিক ও হ্যাশট্যাগ",Icons.Default.VideoLibrary,onSocialMedia)}
 item{FeatureCard("Phone Assistant","স্ক্রিন বোঝা ও অনুমোদিত ফোন কন্ট্রোল",Icons.Default.PhoneAndroid,onChat)}
}}
@Composable private fun FeatureCard(title:String,detail:String,icon:androidx.compose.ui.graphics.vector.ImageVector,action:()->Unit){Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(18.dp)).clickable{action()}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Icon(icon,null,tint=Violet,modifier=Modifier.size(28.dp));Spacer(Modifier.width(14.dp));Column(Modifier.weight(1f)){Text(title,color=Color.White,fontWeight=FontWeight.SemiBold);Text(detail,color=Muted,fontSize=12.sp)};Icon(Icons.Default.ChevronRight,null,tint=Muted)}}

private data class ChatLine(val role:String,val text:String,val time:Long=System.currentTimeMillis())
private data class ChatAttachment(val uri:android.net.Uri,val name:String,val mimeType:String)
private data class ChatSession(val id:String,val title:String,val lines:List<ChatLine>,val updated:Long=System.currentTimeMillis())
private fun newSession()=ChatSession(java.util.UUID.randomUUID().toString(),"নতুন চ্যাট",emptyList())
private fun stamp(t:Long)=java.text.SimpleDateFormat("dd MMM, HH:mm",java.util.Locale("bn","BD")).format(java.util.Date(t))
private fun loadSessions(c:Context):List<ChatSession>{return try{val raw=c.getSharedPreferences("nexus_sessions",0).getString("data",null);if(raw!=null){val a=JSONArray(raw);(0 until a.length()).map{i->val o=a.getJSONObject(i);val x=o.optJSONArray("lines")?:JSONArray();ChatSession(o.getString("id"),o.optString("title","নতুন চ্যাট"),(0 until x.length()).map{n->val l=x.getJSONObject(n);ChatLine(l.optString("role"),l.optString("text"),l.optLong("time",System.currentTimeMillis()))},o.optLong("updated",System.currentTimeMillis()))}}else{val a=JSONArray(c.getSharedPreferences("nexus_chat",0).getString("lines","[]"));val l=(0 until a.length()).map{i->val o=a.getJSONObject(i);ChatLine(o.getString("role"),o.getString("text"))};if(l.isEmpty())emptyList() else listOf(ChatSession("legacy","আগের কথোপকথন",l))}}catch(_:Exception){emptyList()}}
private fun saveSessions(c:Context,s:List<ChatSession>){val a=JSONArray();s.take(40).forEach{v->val l=JSONArray();v.lines.takeLast(120).forEach{x->l.put(JSONObject().put("role",x.role).put("text",x.text).put("time",x.time))};a.put(JSONObject().put("id",v.id).put("title",v.title).put("updated",v.updated).put("lines",l))};c.getSharedPreferences("nexus_sessions",0).edit().putString("data",a.toString()).apply()}

@Composable private fun ChatScreen(context:Context,chatId:String,latestApkPath:String,latestPreviewPath:String,onOpenPreview:()->Unit,onInstallLatest:()->Unit,onBuildProject:(NexusProjectKind,String)->Unit,onArtifactReady:(File)->Unit,onWebsitePreviewReady:(File)->Unit,onArtifactsCleared:()->Unit,onNew:()->Unit){
 val sessions=remember{mutableStateListOf<ChatSession>().also{it.addAll(loadSessions(context))}}
 var inlineBuilder by remember { mutableStateOf(false) }
 var active by remember(chatId){mutableStateOf(chatId)};LaunchedEffect(chatId){active=chatId;inlineBuilder=false}
 var draft by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var job by remember{mutableStateOf<Job?>(null)}
 var editIndex by remember{mutableIntStateOf(-1)};var editText by remember{mutableStateOf("")}
 val attachments=remember{mutableStateListOf<ChatAttachment>()}
 var inlineKind by remember { mutableStateOf(NexusProjectKind.ANDROID_APP) }
 var inlineDescription by remember { mutableStateOf("") }
 fun openInlineBuilder(kind: NexusProjectKind, prompt: String) { inlineKind=kind; inlineDescription=prompt; inlineBuilder=true }
 fun detectProjectKind(prompt: String): NexusProjectKind? {
  val p=prompt.lowercase()
  if (!listOf("তৈরি","বানিয়ে","বানিয়ে","বনাও","create","build","make","develop").any { p.contains(it) }) return null
  return when {
   listOf("ওয়েবসাইট","ওয়েবসাইট","website","web site").any { p.contains(it) } -> NexusProjectKind.WEBSITE
   listOf("গেম","game").any { p.contains(it) } -> if (p.contains("godot")) NexusProjectKind.GODOT_GAME else NexusProjectKind.HTML_GAME
   listOf("অ্যাপ","এপ","apk","app").any { p.contains(it) } -> NexusProjectKind.ANDROID_APP
   else -> null
  }
 }
 val attachmentPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->uris.forEach{uri->try{context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){};val mime=context.contentResolver.getType(uri)?:"application/octet-stream";val name=try{context.contentResolver.query(uri,null,null,null,null)?.use{c->val ix=c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);if(c.moveToFirst()&&ix>=0)c.getString(ix)else "ফাইল"}?:"ফাইল"}catch(_:Exception){"ফাইল"};attachments.add(ChatAttachment(uri,name,mime))}}
 val scope=rememberCoroutineScope();val current=sessions.firstOrNull{it.id==active}?:newSession()
 val lines=remember(active){mutableStateListOf<ChatLine>().also{it.addAll(current.lines)}}
 fun persist(){val title=lines.firstOrNull{it.role=="user"}?.text?.take(30)?.ifBlank{current.title}?:current.title;val s=ChatSession(active,title,lines.toList(),System.currentTimeMillis());val i=sessions.indexOfFirst{it.id==active};if(i>=0)sessions[i]=s else sessions.add(0,s);saveSessions(context,sessions.sortedByDescending{it.updated})}
 fun generate(prompt:String,addUser:Boolean,files:List<ChatAttachment> = emptyList()){if(busy)return;error="";val displayPrompt=prompt+if(files.isNotEmpty())"\n\n📎 "+files.joinToString(", "){it.name}else"";if(addUser)lines.add(ChatLine("user",displayPrompt));lines.add(ChatLine("assistant",""));persist();busy=true;job=scope.launch{try{val provider=context.getSharedPreferences("nexus_settings",0).getString("provider","Auto")?:"Auto";val history=lines.dropLast(1).takeLast(10).joinToString("\n"){(if(it.role=="user")"User: " else "NEXUS: ")+it.text}.takeLast(8000);val answer=withContext(Dispatchers.IO){val payloads=files.map{file->val bytes=context.contentResolver.openInputStream(file.uri)?.use{it.readBytes()}?:throw IllegalStateException("${file.name} পড়া যায়নি");if(bytes.size>20*1024*1024)throw IllegalStateException("${file.name} ২০ MB-এর বেশি; ছোট ফাইল দাও।");AiAttachment(file.name,file.mimeType,bytes)};AiClient.askStreaming(context,provider,history,payloads){piece->android.os.Handler(android.os.Looper.getMainLooper()).post{if(lines.lastOrNull()?.role=="assistant")lines[lines.lastIndex]=lines.last().copy(text=lines.last().text+piece)}}};if(lines.lastOrNull()?.role=="assistant")lines[lines.lastIndex]=lines.last().copy(text=answer);persist()}catch(e:Exception){if(lines.lastOrNull()?.role=="assistant"&&lines.last().text.isBlank())lines.removeAt(lines.lastIndex);error=if(e is CancellationException)"উত্তর তৈরি থামানো হয়েছে।" else e.message?:"উত্তর পাওয়া যায়নি।";persist()}finally{busy=false;job=null}}}
 val list=androidx.compose.foundation.lazy.rememberLazyListState()
 LaunchedEffect(lines.size,lines.lastOrNull()?.text){if(lines.isNotEmpty())list.animateScrollToItem(lines.lastIndex)}
 Column(Modifier.fillMaxSize()){
  Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("NEXUS",color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Black,letterSpacing=3.sp);Text(current.title,color=Muted,fontSize=11.sp,maxLines=1)};TextButton(onClick={inlineBuilder=false;onNew()}){Icon(Icons.Default.Add,null,tint=Violet);Text("নতুন",color=Violet)}}
  LazyColumn(state=list,modifier=Modifier.weight(1f).fillMaxWidth().padding(horizontal=12.dp),contentPadding=PaddingValues(vertical=8.dp)){
   if(lines.isEmpty())item{Box(Modifier.fillMaxWidth().padding(top=80.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Forum,null,tint=Violet,modifier=Modifier.size(48.dp));Text("Nexus-এর সঙ্গে কথা শুরু করো",color=Color.White,fontWeight=FontWeight.Bold);Text("Settings-এ Gemini বা Groq API Key যোগ করো",color=Muted,fontSize=12.sp)}}}
   items(lines.size){i->val line=lines[i];Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=if(line.role=="user")Arrangement.End else Arrangement.Start){Column(Modifier.widthIn(max=310.dp).background(if(line.role=="user")Color(0xFF38245B) else Panel,RoundedCornerShape(18.dp)).padding(13.dp)){Text(if(line.role=="user")"তুমি" else "NEXUS",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(4.dp));Text(line.text.ifBlank{if(busy&&i==lines.lastIndex)"উত্তর তৈরি হচ্ছে…" else ""},color=Color.White,fontSize=14.sp);Text(stamp(line.time),color=Muted,fontSize=9.sp);Row{if(line.text.isNotBlank())TextButton(onClick={val cb=context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cb.setPrimaryClip(android.content.ClipData.newPlainText("NEXUS",line.text))},contentPadding=PaddingValues(2.dp)){Text("কপি",color=Muted,fontSize=10.sp)};if(line.role=="user"&&!busy)TextButton(onClick={editIndex=i;editText=line.text},contentPadding=PaddingValues(2.dp)){Text("সম্পাদনা",color=Violet,fontSize=10.sp)};if(line.role=="assistant"&&i==lines.lastIndex&&!busy)TextButton(onClick={val p=lines.take(i).lastOrNull{it.role=="user"}?.text;if(p!=null){lines.removeAt(i);persist();generate(p,false)}},contentPadding=PaddingValues(2.dp)){Text("আবার তৈরি",color=Violet,fontSize=10.sp)}}}}
   }
   if(error.isNotBlank())item{Text(error,color=Color(0xFFFF8A8A),modifier=Modifier.padding(8.dp))}
  if(inlineBuilder)item {
   ProjectBuilderScreen(context,inlineKind,inlineDescription,onArtifactReady=onArtifactReady,onWebsitePreviewReady=onWebsitePreviewReady,onArtifactsCleared=onArtifactsCleared)
  }
  }
  if (latestPreviewPath.isNotBlank() && File(latestPreviewPath).exists()) {
   Row(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=5.dp).background(Color(0xFF211638), RoundedCornerShape(14.dp)).padding(horizontal=12.dp, vertical=8.dp), verticalAlignment=Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
     Text("Website Preview প্রস্তুত", color=Color.White, fontWeight=FontWeight.SemiBold, fontSize=12.sp)
     Text("ফোনে তৈরি করা local preview", color=Muted, fontSize=10.sp)
    }
    Button(onClick=onOpenPreview, colors=ButtonDefaults.buttonColors(containerColor=Violet), contentPadding=PaddingValues(horizontal=12.dp, vertical=7.dp)) { Text("Preview", fontSize=11.sp) }
   }
  }
  if (latestApkPath.isNotBlank() && File(latestApkPath).exists()) {
   Row(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=5.dp).background(Color(0xFF211638), RoundedCornerShape(14.dp)).padding(horizontal=12.dp, vertical=8.dp), verticalAlignment=Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
     Text("NEXUS Test Build প্রস্তুত", color=Color.White, fontWeight=FontWeight.SemiBold, fontSize=12.sp)
     Text("APK ফাইল পাওয়া গেছে • ইনস্টল করে পরীক্ষা করো", color=Muted, fontSize=10.sp)
    }
    Button(onClick=onInstallLatest, colors=ButtonDefaults.buttonColors(containerColor=Violet), contentPadding=PaddingValues(horizontal=12.dp, vertical=7.dp)) { Text("পরীক্ষা করো", fontSize=11.sp) }
   }
  }
  if(attachments.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){attachments.forEachIndexed{index,file->AssistChip(onClick={attachments.removeAt(index)},label={Text(file.name,maxLines=1)},leadingIcon={Icon(Icons.Default.AttachFile,null)},trailingIcon={Icon(Icons.Default.Close,null)})}}
  Row(Modifier.fillMaxWidth().padding(10.dp).background(Panel,RoundedCornerShape(24.dp)).padding(7.dp),verticalAlignment=Alignment.CenterVertically){IconButton(enabled=!busy,onClick={attachmentPicker.launch(arrayOf("*/*"))}){Icon(Icons.Default.Add,"ছবি, ভিডিও বা ফাইল যোগ করো",tint=Violet)};OutlinedTextField(value=draft,onValueChange={draft=it},modifier=Modifier.weight(1f),placeholder={Text("এখানে লিখো…",color=Muted)},maxLines=4,colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Violet,unfocusedBorderColor=Color.Transparent,focusedTextColor=Color.White,unfocusedTextColor=Color.White,cursorColor=Violet));if(busy)IconButton(onClick={AiClient.cancelCurrentStream();job?.cancel()}){Icon(Icons.Default.Stop,"Stop",tint=Color(0xFFFF8A8A))};IconButton(enabled=!busy&&(draft.isNotBlank()||attachments.isNotEmpty()),onClick={val p=draft.trim().ifBlank{"সংযুক্ত ফাইলগুলো দেখো এবং বুঝিয়ে দাও।"};val picked=attachments.toList();attachments.clear();draft="";val revision=picked.isEmpty()&&inlineBuilder&&listOf("উন্নত","আপডেট","পরিবর্তন","ঠিক কর","সমস্যা","যোগ কর","বাড়াও","বাড়াও","improve","update","fix","change","add feature","make it better").any{p.lowercase().contains(it.lowercase())};val kind=if(picked.isEmpty())detectProjectKind(p) else null;if(revision){lines.add(ChatLine("user",p));lines.add(ChatLine("assistant","আগের project-এর নির্দেশনা পেয়েছি। নিচের কোড কার্ড থেকে “আগের project-এর কোড আপডেট করো” চাপলে আগের কাজ ও feature ধরে নতুন Version তৈরি হবে।"));persist();inlineDescription=inlineDescription+"\n\nপরবর্তী Version-এর নতুন নির্দেশনা:\n"+p}else if(kind!=null){lines.add(ChatLine("user",p));lines.add(ChatLine("assistant","তোমার আইডিয়াটি বুঝেছি। নিচে কোড তৈরি করো চাপলে source code তৈরি হবে। তারপর কোড কার্ড থেকে Preview, HTML, Copy অথবা APK Build করতে পারবে।"));persist();openInlineBuilder(kind,p)}else generate(p,true,picked)}){Icon(Icons.Default.Send,"Send",tint=Violet)}}
 }
 if(editIndex>=0)AlertDialog(onDismissRequest={editIndex=-1},title={Text("মেসেজ সম্পাদনা")},text={OutlinedTextField(value=editText,onValueChange={editText=it},modifier=Modifier.fillMaxWidth(),minLines=2)},confirmButton={TextButton(onClick={val n=editIndex;if(editText.isNotBlank()&&n in lines.indices){while(lines.size>n)lines.removeAt(lines.lastIndex);val p=editText.trim();lines.add(ChatLine("user",p));persist();editIndex=-1;generate(p,false)}else editIndex=-1}){Text("সম্পাদনা করে পাঠাও")}},dismissButton={TextButton(onClick={editIndex=-1}){Text("বাতিল")}})
}
@Composable private fun HistoryScreen(context:Context,onOpen:(String)->Unit){
 val sessions=remember{mutableStateListOf<ChatSession>().also{it.addAll(loadSessions(context))}};var rename by remember{mutableStateOf<String?>(null)};var name by remember{mutableStateOf("")};var delete by remember{mutableStateOf<String?>(null)}
 Column(Modifier.fillMaxSize()){Header("CONVERSATION HISTORY");Row(Modifier.fillMaxWidth().padding(horizontal=18.dp),horizontalArrangement=Arrangement.End){TextButton(onClick={val s=newSession();sessions.add(0,s);saveSessions(context,sessions);onOpen(s.id)}){Icon(Icons.Default.Add,null);Text("নতুন চ্যাট")}}
 if(sessions.isEmpty())Text("এখনো কোনো কথোপকথন নেই।",color=Muted,modifier=Modifier.padding(22.dp))else LazyColumn{items(sessions){s->Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=5.dp).background(Panel,RoundedCornerShape(15.dp)).clickable{onOpen(s.id)}.padding(13.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(s.title,color=Color.White,fontWeight=FontWeight.SemiBold,maxLines=1);Text("${s.lines.size}টি মেসেজ • ${stamp(s.updated)}",color=Muted,fontSize=10.sp);Text(s.lines.lastOrNull()?.text.orEmpty(),color=Muted,fontSize=11.sp,maxLines=1)};IconButton(onClick={rename=s.id;name=s.title}){Icon(Icons.Default.Edit,null,tint=Violet)};IconButton(onClick={delete=s.id}){Icon(Icons.Default.Delete,null,tint=Color(0xFFFF8A8A))}}}}}
 if(rename!=null)AlertDialog(onDismissRequest={rename=null},title={Text("চ্যাটের নাম পরিবর্তন")},text={OutlinedTextField(value=name,onValueChange={name=it},singleLine=true)},confirmButton={TextButton(onClick={val i=sessions.indexOfFirst{it.id==rename};if(i>=0)sessions[i]=sessions[i].copy(title=name.trim().ifBlank{"নতুন চ্যাট"});saveSessions(context,sessions);rename=null}){Text("সংরক্ষণ")}},dismissButton={TextButton(onClick={rename=null}){Text("বাতিল")}})
 if(delete!=null)AlertDialog(onDismissRequest={delete=null},title={Text("চ্যাট মুছবে?")},text={Text("এই কথোপকথনটি মুছে যাবে।")},confirmButton={TextButton(onClick={sessions.removeAll{it.id==delete};saveSessions(context,sessions);delete=null}){Text("মুছে ফেলো")}},dismissButton={TextButton(onClick={delete=null}){Text("বাতিল")}})
}

@Composable private fun HandsFreePanel(context: Context) {
 val voicePrefs = context.getSharedPreferences("nexus_hands_free", 0)
 var selectedVoice by remember { mutableStateOf(voicePrefs.getString("neural_voice", "Leda") ?: "Leda") }
 var selectedStyle by remember { mutableStateOf(voicePrefs.getString("neural_style", "কোমল, স্বাভাবিক বাংলাদেশি বাংলা উচ্চারণ; কথোপকথনের মতো উষ্ণ ও পরিষ্কার।") ?: "") }
 var enabled by remember { mutableStateOf(voicePrefs.getBoolean("active", false)) }
 val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (granted) {
   val intent = Intent(context, NexusHandsFreeService::class.java)
   if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
   enabled = true
  }
 }
 Column(Modifier.fillMaxWidth().padding(top=10.dp).background(Panel, RoundedCornerShape(18.dp)).padding(14.dp)) {
  Row(verticalAlignment = Alignment.CenterVertically) {
   Icon(Icons.Default.RecordVoiceOver, null, tint = Violet, modifier = Modifier.size(26.dp))
   Spacer(Modifier.width(10.dp))
   Column(Modifier.weight(1f)) {
    Text("NEXUS HANDS-FREE", color = Violet, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    Text(if (enabled) "ব্যাকগ্রাউন্ডে মাইক চালু • “Hey NEXUS” বলো" else "একবার চালু করলেই বারবার বাটন চাপতে হবে না", color = Muted, fontSize = 11.sp)
   }
   if (enabled) Icon(Icons.Default.Mic, null, tint = Color(0xFF8FE0B0))
  }
  Spacer(Modifier.height(10.dp))
  Text("Neural Bengali Voice • কণ্ঠ বেছে নাও", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
  Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
   listOf("Leda" to "নারী-স্টাইল • Youthful", "Aoede" to "নারী-স্টাইল • Breezy", "Charon" to "পুরুষ-স্টাইল • Informative", "Orus" to "পুরুষ-স্টাইল • Firm").forEach { (voice, label) ->
    FilterChip(selected = selectedVoice == voice, onClick = {
     selectedVoice = voice
     selectedStyle = if (voice == "Leda" || voice == "Aoede") "কোমল, স্বাভাবিক বাংলাদেশি বাংলা নারী-স্টাইল কণ্ঠ; উষ্ণ, বন্ধুত্বপূর্ণ ও পরিষ্কার উচ্চারণ।"
      else "স্বাভাবিক বাংলাদেশি বাংলা পুরুষ-স্টাইল কণ্ঠ; আত্মবিশ্বাসী, উষ্ণ, পরিষ্কার উচ্চারণ এবং স্বাভাবিক কথার গতি।"
     voicePrefs.edit().putString("neural_voice", voice).putString("neural_style", selectedStyle).apply()
    }, label = { Text(label, fontSize = 10.sp) })
   }
  }
  Text("Neural Voice-এর জন্য Gemini API Key প্রয়োজন। উত্তর বাক্য ধরে তৈরি ও চালানো হয়; একই বাক্য আবার এলে ক্যাশ থেকে দ্রুত বাজবে। Neural Voice ব্যর্থ হলে রোবট কণ্ঠে জোর করে বদলাবে না।", color = Muted, fontSize = 10.sp)
  Button(onClick = {
   if (enabled) {
    context.startService(Intent(context, NexusHandsFreeService::class.java).setAction(NexusHandsFreeService.ACTION_STOP))
    enabled = false
   } else if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
    val intent = Intent(context, NexusHandsFreeService::class.java)
    if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
    enabled = true
   } else permission.launch(android.Manifest.permission.RECORD_AUDIO)
  }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (enabled) Color(0xFF62364B) else Violet)) {
   Icon(if (enabled) Icons.Default.Stop else Icons.Default.Mic, null)
   Spacer(Modifier.width(8.dp))
   Text(if (enabled) "Hands-free বন্ধ করো" else "Hands-free চালু করো")
  }
  Text("চালু থাকলে স্ক্রিন বন্ধ বা অন্য অ্যাপে থাকলেও wake phrase শোনার চেষ্টা করবে। NEXUS কথা বলার সময় কথা শুরু করলে উত্তর থামিয়ে শোনার চেষ্টা করবে। মাইক্রোফোন ব্যবহারের স্থায়ী নোটিফিকেশন থাকবে।", color = Muted, fontSize = 10.sp)
 }
}

@Composable private fun VoiceScreen(context:Context){
 var status by remember{mutableStateOf("শুরু করতে মাইক্রোফোন বোতাম চাপো")}
 var listening by remember{mutableStateOf(false)}
 var busy by remember{mutableStateOf(false)}
 var transcript by remember{mutableStateOf("")}
 var reply by remember{mutableStateOf("")}
 var tts by remember{mutableStateOf<TextToSpeech?>(null)}
 var liveSession by remember{mutableStateOf<GeminiLiveSession?>(null)}
 var liveStatus by remember{mutableStateOf("Gemini Live এখন বন্ধ")}
 var liveInput by remember{mutableStateOf("")}
 var liveOutput by remember{mutableStateOf("")}
 var voiceName by remember{mutableStateOf("Kore")}
 val scope=rememberCoroutineScope()
 val recognizer=remember{if(SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null}
 fun connectLive(){
  if(liveSession!=null)return
  liveInput="";liveOutput=""
  val session=GeminiLiveSession(context,voiceName,
   onStatus={value->liveStatus=value;if(value.startsWith("Live সেশন বন্ধ")||value.startsWith("সার্ভার সেটআপের আগেই সংযোগ বন্ধ করেছে")||value=="সংযোগ বিচ্ছিন্ন")liveSession=null},
   onTranscript={text,isInput->if(isInput)liveInput=(liveInput+" "+text).trim() else liveOutput=(liveOutput+" "+text).trim()},
   onError={liveStatus="ত্রুটি: $it"})
  liveSession=session
  try {
   session.connect()
  } catch (e: Exception) {
   liveSession=null
   liveStatus="ত্রুটি: Live শুরু করা যায়নি — ${e.message ?: e.javaClass.simpleName}"
  }
 }
 fun stopLive(){liveSession?.stop();liveSession=null;liveStatus="Gemini Live বন্ধ"}
 val livePermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(granted)connectLive() else liveStatus="লাইভ কথোপকথনের জন্য মাইক্রোফোন অনুমতি প্রয়োজন"
 }
 DisposableEffect(Unit){
  val engine=TextToSpeech(context){result->if(result==TextToSpeech.SUCCESS){tts?.language=Locale("bn","BD")}}
  tts=engine
  onDispose{liveSession?.stop();recognizer?.destroy();engine.stop();engine.shutdown();tts=null}
 }
 DisposableEffect(recognizer){
  if(recognizer!=null)recognizer.setRecognitionListener(object:RecognitionListener{
   override fun onReadyForSpeech(params:Bundle?){status="তোমার কথা শুনছি"}
   override fun onBeginningOfSpeech(){status="শুনছি…"}
   override fun onRmsChanged(rmsdB:Float){}
   override fun onBufferReceived(buffer:ByteArray?){}
   override fun onEndOfSpeech(){listening=false;status="কথা বুঝে নিচ্ছি…"}
   override fun onError(error:Int){listening=false;if(!busy)status="ভয়েস ইনপুট পাওয়া যায়নি (কোড $error)। আবার চেষ্টা করো।"}
   override fun onResults(results:Bundle?){
    val spoken=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    listening=false
    if(spoken.isBlank()){status="কথা বোঝা যায়নি। আবার বলো।";return}
    transcript=spoken;busy=true;status="NEXUS উত্তর তৈরি করছে…";reply=""
    scope.launch{
     try{
      val provider=context.getSharedPreferences("nexus_settings",0).getString("provider","Auto")?:"Auto"
      val answer=withContext(Dispatchers.IO){AiClient.askStreaming(context,provider,spoken){piece->android.os.Handler(android.os.Looper.getMainLooper()).post{reply+=piece}}}
      reply=answer;status="উত্তর প্রস্তুত"
      val engine=tts
      if(engine!=null){engine.language=Locale("bn","BD");engine.speak(answer,TextToSpeech.QUEUE_FLUSH,null,"nexus_voice_reply")}
     }catch(e:Exception){status=e.message?: "উত্তর পাওয়া যায়নি"}finally{busy=false}
    }
   }
   override fun onPartialResults(partialResults:Bundle?){}
   override fun onEvent(eventType:Int,params:Bundle?){}
  })
  onDispose{recognizer?.setRecognitionListener(null)}
 }
 fun startListening(){
  if(recognizer==null){status="এই ফোনে Speech Recognition পাওয়া যায়নি";return}
  if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
   val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);putExtra(RecognizerIntent.EXTRA_LANGUAGE,"bn-BD");putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)}
   recognizer.startListening(i);listening=true;status="শুনছি…"
  }else livePermission.launch(android.Manifest.permission.RECORD_AUDIO)
 }
 Column(Modifier.fillMaxSize().padding(horizontal=18.dp).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
  Header("HANDS-FREE VOICE • BENGALI")
  HandsFreePanel(context)
  Column(Modifier.fillMaxWidth().padding(top=10.dp).background(Panel,RoundedCornerShape(18.dp)).padding(14.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
    Column(Modifier.weight(1f)){
     Text("GEMINI REAL-TIME LIVE • পরীক্ষামূলক",color=Violet,fontWeight=FontWeight.Bold,fontSize=12.sp)
     Text(liveStatus,color=Muted,fontSize=11.sp)
    }
    Icon(Icons.Default.GraphicEq,null,tint=Violet,modifier=Modifier.size(28.dp))
   }
   Spacer(Modifier.height(10.dp))
   Text("ভয়েস নির্বাচন",color=Color.White,fontSize=12.sp)
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    listOf("Kore","Aoede","Leda","Zephyr").forEach{v->FilterChip(selected=voiceName==v,onClick={voiceName=v},label={Text(v)},enabled=liveSession==null)}
   }
   Button(onClick={
    if(liveSession!=null)stopLive()
    else if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)connectLive()
    else livePermission.launch(android.Manifest.permission.RECORD_AUDIO)
   },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=if(liveSession!=null)Color(0xFF5A3448) else Violet)){
    Icon(if(liveSession!=null)Icons.Default.CallEnd else Icons.Default.Waves,null);Spacer(Modifier.width(8.dp));Text(if(liveSession!=null)"Live Call বন্ধ করো" else "Gemini Live শুরু করো")
   }
   if(liveInput.isNotBlank()){Text("তুমি বলছ",color=Violet,fontSize=11.sp);Text(liveInput,color=Color.White,fontSize=13.sp,modifier=Modifier.padding(bottom=7.dp))}
   if(liveOutput.isNotBlank()){Text("NEXUS বলছে",color=Violet,fontSize=11.sp);Text(liveOutput,color=Color.White,fontSize=13.sp)}
   Text("এই মোডে মাইক্রোফোন থেকে ১৬ kHz অডিও পাঠানো এবং AI-এর ২৪ kHz অডিও সরাসরি শোনার ব্যবস্থা আছে। API ব্যবহার অনুযায়ী চার্জ/কোটা লাগতে পারে।",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=8.dp))
  }
  Spacer(Modifier.height(18.dp))
  Box(Modifier.size(132.dp).background(Brush.radialGradient(listOf(Violet.copy(alpha=if(listening).9f else .55f),Color(0xFF321A5C),Ink)),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.GraphicEq,null,tint=Color.White,modifier=Modifier.size(62.dp))}
  Spacer(Modifier.height(12.dp));Text("Fallback Voice",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold);Text(status,color=Muted,fontSize=12.sp)
  if(transcript.isNotBlank())Column(Modifier.fillMaxWidth().padding(top=12.dp).background(Panel,RoundedCornerShape(16.dp)).padding(13.dp)){Text("তুমি বলেছ",color=Violet,fontSize=11.sp);Text(transcript,color=Color.White)}
  if(reply.isNotBlank())Column(Modifier.fillMaxWidth().padding(top=8.dp).background(Panel,RoundedCornerShape(16.dp)).padding(13.dp)){Text("NEXUS",color=Violet,fontSize=11.sp);Text(reply,color=Color.White)}
  Spacer(Modifier.height(12.dp))
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
   Button(onClick={if(listening){recognizer?.stopListening();listening=false;status="শোনা বন্ধ"}else startListening()},enabled=!busy,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Violet)){Icon(if(listening)Icons.Default.Stop else Icons.Default.Mic,null);Spacer(Modifier.width(7.dp));Text(if(listening)"থামাও" else "কথা বলো")}
   OutlinedButton(onClick={recognizer?.cancel();tts?.stop();listening=false;busy=false;status="ভয়েস সেশন বন্ধ"},modifier=Modifier.weight(1f)){Icon(Icons.Default.CallEnd,null);Spacer(Modifier.width(6.dp));Text("বন্ধ")}
  }
  Text("Fallback মোডে Speech-to-Text ও AI Voice Reply পালাক্রমে কাজ করে।",color=Muted,fontSize=10.sp,modifier=Modifier.padding(vertical=14.dp))
 }
}

@Composable private fun SettingsScreen(context:Context){
 val prefs=context.getSharedPreferences("nexus_settings",0)
 val providers=AiClient.providers
 var provider by remember{mutableStateOf(prefs.getString("provider","Auto")?:"Auto")}
 val keys= remember {
  mutableStateMapOf<String,String>().apply {
   providers.filter{it!="Auto"}.forEach{put(it,KeyVault.read(context,it))}
  }
 }
 var saved by remember{mutableStateOf(false)}
 LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp)){
  item{Header("CONTROL YOUR AI")}
  item{Column(Modifier.padding(horizontal=18.dp).background(Panel,RoundedCornerShape(18.dp)).padding(16.dp)){
   Text("AI PROVIDER",color=Violet,fontWeight=FontWeight.Bold)
   Text("Auto রাখলে NEXUS কার্যকর Key ও মডেল খুঁজে নিজে চেষ্টা করবে।",color=Muted,fontSize=11.sp)
   Spacer(Modifier.height(10.dp))
   Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
    providers.forEach{p->FilterChip(selected=provider==p,onClick={provider=p;prefs.edit().putString("provider",p).apply()},label={Text(p)},colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF38245B),selectedLabelColor=Color.White))}
   }
   Spacer(Modifier.height(14.dp))
   providers.filter{it!="Auto"}.forEach{p->
    Text("$p API Key",color=Color.White,fontWeight=FontWeight.SemiBold)
    OutlinedTextField(value=keys[p]?: "",onValueChange={keys[p]=it;saved=false},modifier=Modifier.fillMaxWidth(),placeholder={Text("$p key")},singleLine=true,visualTransformation=PasswordVisualTransformation())
    Spacer(Modifier.height(9.dp))
   }
   Button(onClick={
    providers.filter{it!="Auto"}.forEach{KeyVault.save(context,it,keys[it]?.trim().orEmpty())}
    prefs.edit().putString("provider",provider).apply();saved=true
   },colors=ButtonDefaults.buttonColors(containerColor=Violet)){Text("Save API Keys")}
   if(saved)Text("API Keys Android Keystore দিয়ে এনক্রিপ্ট করে সংরক্ষণ করা হয়েছে।",color=Color(0xFF8FE0B0),fontSize=12.sp)
   Text("সমর্থিত সংযোগ: Gemini, Groq, OpenAI, Claude, Grok ও OpenRouter। প্রতিটি Provider-এর নিজস্ব API Key ও অনুমতি প্রয়োজন।",color=Muted,fontSize=11.sp)
  }}
  item{RecoveryAndIntegrationCard(context)}
  item{GitHubSettingsCard(context)}
  item{SettingRow("Model Selection & Fallback","মডেল তালিকা API থেকে খোঁজা, বিকল্প মডেল ও Provider fallback")}
  item{SettingRow("Voice & Wake Word","Hands-free voice service আছে; নিরবচ্ছিন্ন Live Call ও wake-word reliability এখনো ডিভাইস টেস্ট ও উন্নয়নের পর্যায়ে।")}
  item{SettingRow("Phone Control & Permissions","Accessibility ভিত্তি যুক্ত আছে; স্ক্রিন পড়া ও gesture control এখনো সক্রিয় নয়।")}
  item{PhoneControlCard(context)}
  item{SettingRow("Creative Studio","Image ও video generation-এর জন্য provider/API integration প্রয়োজন; এই build-এ পূর্ণ studio চালু নয়।")}
  item{SettingRow("APK Builder","চ্যাটের ভেতরের Android APK, Website preview ও Godot source workflow বিদ্যমান।")}
  item{SettingRow("Social Media Accounts","নিরাপদ account connection এখনো চালু নয়; কোনো social account-এ স্বয়ংক্রিয় প্রবেশ করা হয় না।")}
 }
}



@Composable private fun RecoveryAndIntegrationCard(context: Context) {
 val providers = AiClient.providers.filter { it != "Auto" }
 val configured = providers.filter { KeyVault.read(context, it).isNotBlank() }
 var autoRetry by remember { mutableStateOf(NexusRecovery.isAutoRetryEnabled(context)) }
 var online by remember { mutableStateOf(NexusRecovery.hasValidatedInternet(context)) }
 var diagnostic by remember { mutableStateOf("") }
 Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(18.dp)).padding(16.dp)) {
  Row(verticalAlignment=Alignment.CenterVertically) {
   Icon(Icons.Default.Hub,null,tint=Violet,modifier=Modifier.size(25.dp))
   Spacer(Modifier.width(10.dp))
   Column(Modifier.weight(1f)) {
    Text("UNIVERSAL INTEGRATION HUB",color=Violet,fontWeight=FontWeight.Bold)
    Text("${configured.size}/${providers.size} AI provider key সংযুক্ত",color=Muted,fontSize=11.sp)
   }
   Text(if(online)"ONLINE" else "OFFLINE",color=if(online)Color(0xFF8FE0B0) else Color(0xFFFFB080),fontSize=10.sp,fontWeight=FontWeight.Bold)
  }
  Spacer(Modifier.height(8.dp))
  Text("চালু Provider: ${configured.joinToString().ifBlank { "এখনো কোনো API Key নেই" }}",color=Color.White,fontSize=12.sp)
  Text("এই Hub বর্তমানে AI provider key ও fallback নির্বাচন সামলায়। তৃতীয় পক্ষের অ্যাপ/সোশ্যাল অ্যাকাউন্টের সংযোগ আলাদা API ও অনুমতি ছাড়া সক্রিয় নয়।",color=Muted,fontSize=10.sp)
  Divider(color=Color(0xFF352A49),modifier=Modifier.padding(vertical=10.dp))
  Row(verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text("OFFLINE RECOVERY",color=Violet,fontWeight=FontWeight.Bold)
    Text("কোনো token না পাঠিয়ে নেটওয়ার্ক অবস্থা যাচাই; transient error হলে একবার retry।",color=Muted,fontSize=10.sp)
   }
   Switch(checked=autoRetry,onCheckedChange={autoRetry=it;NexusRecovery.setAutoRetryEnabled(context,it)})
  }
  Row(verticalAlignment=Alignment.CenterVertically) {
   Text(if(online)"ইন্টারনেট সংযোগ যাচাইকৃত" else "ইন্টারনেট যাচাই হয়নি",color=Muted,fontSize=11.sp,modifier=Modifier.weight(1f))
   TextButton(onClick={online=NexusRecovery.hasValidatedInternet(context)}) { Text("আবার যাচাই",color=Violet) }
  }
  OutlinedButton(onClick={diagnostic=NexusRecovery.runSafeRepairs(context)},modifier=Modifier.fillMaxWidth()) {
   Icon(Icons.Default.Build,null);Spacer(Modifier.width(7.dp));Text("Self Check & Safe Repair")
  }
  if(diagnostic.isNotBlank()) Text(diagnostic,color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=7.dp))
 }
}

@Composable private fun GitHubSettingsCard(context: Context) {
 val prefs=context.getSharedPreferences("nexus_github",0)
 var token by remember { mutableStateOf(KeyVault.read(context, "GitHub")) }
 var status by remember { mutableStateOf(prefs.getString("connection_status","") ?: "") }
 var busy by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(18.dp)).padding(16.dp)) {
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text("GITHUB • ONE-TIME CONNECTION",color=Violet,fontWeight=FontWeight.Bold)
    Text("একবার Token কানেক্ট করলেই APK Builder ব্যবহার করা যাবে। Repository, Branch বা Workflow আলাদা করে বসাতে হবে না।",color=Muted,fontSize=11.sp)
   }
   Icon(Icons.Default.Code,null,tint=Violet,modifier=Modifier.size(28.dp))
  }
  Spacer(Modifier.height(10.dp))
  OutlinedTextField(value=token,onValueChange={token=it;status="";prefs.edit().putString("connection_status","").apply()},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("github_pat_…")},visualTransformation=PasswordVisualTransformation(),label={Text("GitHub Personal Access Token")})
  Button(enabled=token.isNotBlank()&&!busy,onClick={
   busy=true;status="GitHub account যাচাই হচ্ছে…"
   scope.launch {
    val result=withContext(Dispatchers.IO){try{GitHubTokenClient.verify(token.trim())}catch(e:Exception){"ব্যর্থ: ${e.message ?: "GitHub সংযোগ হয়নি"}"}}
    if(result.startsWith("Connected")){KeyVault.save(context,"GitHub",token.trim());prefs.edit().putBoolean("connected",true).putString("connection_status",result).apply()}
    status=result;busy=false
   }
  },colors=ButtonDefaults.buttonColors(containerColor=Violet)) { Text(if(busy)"যাচাই হচ্ছে…" else "Connect GitHub") }
  if(status.isNotBlank())Text(status,color=if(status.startsWith("Connected"))Color(0xFF8FE0B0) else Muted,fontSize=11.sp)
  if(prefs.getBoolean("connected",false))TextButton(onClick={KeyVault.save(context,"GitHub","");token="";status="Disconnected";prefs.edit().clear().apply()}){Text("Disconnect / Change Token",color=Color(0xFFFF9A9A))}
  Text("Token শুধু এই ডিভাইসে সংরক্ষিত থাকবে। Fine-grained token-এ প্রয়োজনীয় repository ও Actions permission দিতে হবে। Token চ্যাটে পাঠাবে না।",color=Muted,fontSize=10.sp)
 }
}

@Composable private fun PhoneControlCard(context:Context){
 val component=ComponentName(context,NexusAccessibilityService::class.java).flattenToString()
 val enabled=Settings.Secure.getString(context.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any{it.equals(component,true)}
 Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(16.dp)).padding(16.dp)){
  Text("Accessibility Service",color=Color.White,fontWeight=FontWeight.SemiBold)
  Text(if(enabled)"সার্ভিস চালু আছে।" else "সার্ভিস এখনো চালু করা হয়নি।",color=if(enabled)Color(0xFF8FE0B0) else Muted,fontSize=12.sp)
  Text("এটি এখন কেবল Accessibility সংযোগের ভিত্তি। স্ক্রিনের লেখা পড়া বা কোনো বোতামে চাপ দেওয়ার কাজ এখনো সক্রিয় নয়।",color=Muted,fontSize=11.sp)
  Button(onClick={context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))},colors=ButtonDefaults.buttonColors(containerColor=Violet)){Text("Accessibility Settings খুলুন")}
 }
}
@Composable private fun SettingRow(title:String,detail:String){Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(16.dp)).padding(16.dp)){Text(title,color=Color.White,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(4.dp));Text(detail,color=Muted,fontSize=12.sp)}}

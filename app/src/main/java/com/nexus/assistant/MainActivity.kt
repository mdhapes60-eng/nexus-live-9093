package com.nexus.assistant

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import org.json.JSONArray
import org.json.JSONObject

private val Ink=Color(0xFF0B0716); private val Panel=Color(0xFF171126); private val Violet=Color(0xFF9B6CFF); private val Muted=Color(0xFFB8AEC9)
class MainActivity:ComponentActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{NexusApp(this)}}}

@Composable fun NexusApp(context:Context){
 var selected by remember{mutableIntStateOf(0)}
 val tabs=listOf("Home","Chat","Voice","History","Settings")
 MaterialTheme(colorScheme=darkColorScheme(background=Ink,surface=Panel,primary=Violet,onBackground=Color.White,onSurface=Color.White)){
  Scaffold(containerColor=Ink,bottomBar={NavigationBar(containerColor=Panel){val icons=listOf(Icons.Default.Home,Icons.Default.Chat,Icons.Default.Mic,Icons.Default.History,Icons.Default.Settings)
   tabs.forEachIndexed{i,label->NavigationBarItem(selected=selected==i,onClick={selected=i},icon={Icon(icons[i],label)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Violet,selectedTextColor=Color.White,indicatorColor=Violet.copy(alpha=.18f),unselectedIconColor=Muted))}}}){padding->
   Box(Modifier.fillMaxSize().padding(padding)){when(selected){0->HomeScreen({selected=1},{selected=2});1->ChatScreen(context);2->VoiceScreen();3->HistoryScreen(context);else->SettingsScreen(context)}}
  }
 }
}
@Composable private fun Header(subtitle:String){Column(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=18.dp)){Text("NEXUS",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.Black,letterSpacing=3.sp);Text(subtitle,color=Muted,fontSize=12.sp)}}
@Composable private fun HomeScreen(onChat:()->Unit,onVoice:()->Unit){LazyColumn(Modifier.fillMaxSize()){
 item{Header("YOUR PERSONAL AI UNIVERSE")}
 item{Box(Modifier.fillMaxWidth().padding(18.dp).height(220.dp).background(Brush.linearGradient(listOf(Color(0xFF28164D),Color(0xFF100C20))),RoundedCornerShape(28.dp)),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Box(Modifier.size(104.dp).background(Brush.radialGradient(listOf(Violet,Color(0xFF4A238A),Color.Transparent)),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.AllInclusive,null,tint=Color.White,modifier=Modifier.size(58.dp))};Spacer(Modifier.height(12.dp));Text("তোমার কথা শুনছি",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold);Text("কী করতে হবে বলো",color=Muted,fontSize=13.sp)}}}
 item{FeatureCard("Live Voice","স্বাভাবিক বাংলায় কথা বলো",Icons.Default.Mic,onVoice)}
 item{FeatureCard("AI Chat","লেখো, প্রশ্ন করো, কাজ দাও",Icons.Default.Chat,onChat)}
 item{FeatureCard("Creative Studio","ছবি, ভিডিও, লেখা ও কোডের কাজ",Icons.Default.AutoAwesome,onChat)}
 item{FeatureCard("Phone Assistant","স্ক্রিন বোঝা ও অনুমোদিত ফোন কন্ট্রোল",Icons.Default.PhoneAndroid,onChat)}
}}
@Composable private fun FeatureCard(title:String,detail:String,icon:androidx.compose.ui.graphics.vector.ImageVector,action:()->Unit){Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(18.dp)).clickable{action()}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Icon(icon,null,tint=Violet,modifier=Modifier.size(28.dp));Spacer(Modifier.width(14.dp));Column(Modifier.weight(1f)){Text(title,color=Color.White,fontWeight=FontWeight.SemiBold);Text(detail,color=Muted,fontSize=12.sp)};Icon(Icons.Default.ChevronRight,null,tint=Muted)}}

private data class ChatLine(val role:String,val text:String)
private fun loadChat(context:Context):List<ChatLine>{return try{val a=JSONArray(context.getSharedPreferences("nexus_chat",0).getString("lines","[]"));(0 until a.length()).map{val o=a.getJSONObject(it);ChatLine(o.getString("role"),o.getString("text"))}}catch(_:Exception){emptyList()}}
private fun saveChat(context:Context,lines:List<ChatLine>){val a=JSONArray();lines.takeLast(100).forEach{a.put(JSONObject().put("role",it.role).put("text",it.text))};context.getSharedPreferences("nexus_chat",0).edit().putString("lines",a.toString()).apply()}

@Composable private fun ChatScreen(context:Context){
 val lines= remember { mutableStateListOf<ChatLine>().also{it.addAll(loadChat(context))} }
 var draft by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")}
 var generationJob by remember{mutableStateOf<Job?>(null)}
 val scope= rememberCoroutineScope()
 val listState=androidx.compose.foundation.lazy.rememberLazyListState()
 LaunchedEffect(lines.size, lines.lastOrNull()?.text){ if(lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex) }
 Column(Modifier.fillMaxSize()){
  Header("AI CONVERSATION")
  LazyColumn(state=listState,modifier=Modifier.weight(1f).fillMaxWidth().padding(horizontal=12.dp),reverseLayout=false,contentPadding=PaddingValues(vertical=8.dp)){
   if(lines.isEmpty()) item{Box(Modifier.fillMaxWidth().padding(top=90.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Forum,null,tint=Violet,modifier=Modifier.size(48.dp));Spacer(Modifier.height(12.dp));Text("Nexus-এর সঙ্গে কথা শুরু করো",color=Color.White,fontWeight=FontWeight.Bold);Text("Settings-এ Gemini বা Groq API Key যোগ করো",color=Muted,fontSize=12.sp)}}}
   items(lines){line->Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=if(line.role=="user")Arrangement.End else Arrangement.Start,verticalAlignment=Alignment.Bottom){Column(Modifier.widthIn(max=310.dp).background(if(line.role=="user")Color(0xFF38245B) else Panel,RoundedCornerShape(18.dp)).padding(13.dp)){Text(if(line.role=="user")"তুমি" else "NEXUS",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(4.dp));Text(line.text,color=Color.White,fontSize=14.sp);if(line.text.isNotBlank())TextButton(onClick={val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NEXUS message",line.text))},contentPadding=PaddingValues(horizontal=2.dp,vertical=0.dp)){Icon(Icons.Default.ContentCopy,null,tint=Muted,modifier=Modifier.size(13.dp));Spacer(Modifier.width(4.dp));Text("কপি",color=Muted,fontSize=10.sp)}}}}
   if(busy)item{Text("Nexus উত্তর তৈরি করছে…",color=Muted,modifier=Modifier.padding(12.dp))}
   if(error.isNotBlank())item{Text(error,color=Color(0xFFFF8A8A),modifier=Modifier.padding(8.dp))}
  }
  Row(Modifier.fillMaxWidth().padding(10.dp).background(Panel,RoundedCornerShape(24.dp)).padding(7.dp),verticalAlignment=Alignment.CenterVertically){
   OutlinedTextField(value=draft,onValueChange={draft=it},modifier=Modifier.weight(1f),placeholder={Text("এখানে লিখো…",color=Muted)},maxLines=4,colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Violet,unfocusedBorderColor=Color.Transparent,focusedTextColor=Color.White,unfocusedTextColor=Color.White,cursorColor=Violet))
   if(busy) IconButton(onClick={
    AiClient.cancelCurrentStream()
    generationJob?.cancel()
   }) { Icon(Icons.Default.Stop,"Stop generation",tint=Color(0xFFFF8A8A)) }
   IconButton(enabled=!busy&&draft.isNotBlank(),onClick={
    val prompt=draft.trim();draft="";error="";lines.add(ChatLine("user",prompt));saveChat(context,lines);busy=true
    generationJob = scope.launch {
     try {
      val provider=context.getSharedPreferences("nexus_settings",0).getString("provider","Auto")?:"Auto"
      val conversation=lines.takeLast(8).joinToString("\n"){line->(if(line.role=="user") "User: " else "NEXUS: ")+line.text}.takeLast(6000)
      lines.add(ChatLine("assistant",""));saveChat(context,lines)
      val answer=withContext(Dispatchers.IO){
       AiClient.askStreaming(context,provider,conversation){ chunk ->
        android.os.Handler(android.os.Looper.getMainLooper()).post {
         val index=lines.lastIndex
         if(index>=0 && lines[index].role=="assistant") lines[index]=lines[index].copy(text=lines[index].text+chunk)
        }
       }
      }
      if(lines.isNotEmpty() && lines.last().role=="assistant") lines[lines.lastIndex]=ChatLine("assistant",answer)
      saveChat(context,lines)
     }catch(e:Exception){
      if(lines.isNotEmpty() && lines.last().role=="assistant" && lines.last().text.isBlank()) lines.removeAt(lines.lastIndex)
      if(e is CancellationException) error="উত্তর তৈরি থামানো হয়েছে।"
      else error=e.message?: "উত্তর পাওয়া যায়নি। API Key ও ইন্টারনেট পরীক্ষা করো।"
     }
     finally{busy=false;generationJob=null}
    }
   }){Icon(Icons.Default.Send,"Send",tint=if(!busy&&draft.isNotBlank())Violet else Muted)}
  }
 }
}

@Composable private fun HistoryScreen(context:Context){val lines= remember { loadChat(context) };Column(Modifier.fillMaxSize()){Header("CONVERSATION HISTORY");if(lines.isEmpty())Text("এখনো কোনো কথোপকথন নেই।",color=Muted,modifier=Modifier.padding(22.dp)) else LazyColumn{items(lines){line->Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=5.dp).background(Panel,RoundedCornerShape(14.dp)).padding(13.dp)){Text(if(line.role=="user")"তুমি" else "NEXUS",color=Violet,fontSize=11.sp);Text(line.text,color=Color.White,maxLines=3)}}}}}

@Composable private fun VoiceScreen(){Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){Header("LIVE VOICE • BENGALI");Spacer(Modifier.weight(1f));Box(Modifier.size(180.dp).background(Brush.radialGradient(listOf(Violet.copy(alpha=.65f),Color(0xFF321A5C),Ink)),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.GraphicEq,null,tint=Color.White,modifier=Modifier.size(76.dp))};Spacer(Modifier.height(22.dp));Text("লাইভ কথোপকথন",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold);Text("লাইভ ভয়েস ইঞ্জিন পরবর্তী ধাপে যুক্ত হবে",color=Muted,fontSize=13.sp);Spacer(Modifier.weight(1f))}}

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
  item{SettingRow("Model Selection & Fallback","মডেল তালিকা API থেকে খোঁজা, বিকল্প মডেল ও Provider fallback")}
  item{SettingRow("Voice & Wake Word","Hey Nexus, voice selection and live mode — পরবর্তী ধাপ")}
  item{SettingRow("Phone Control & Permissions","Accessibility, screen capture and privacy — পরবর্তী ধাপ")}
  item{SettingRow("Creative Studio","Image, video, text and code tools — পরবর্তী ধাপ")}
  item{SettingRow("GitHub & Build Center","Connect repository and build APKs — পরবর্তী ধাপ")}
  item{SettingRow("Social Media Accounts","Authorized account connections — পরবর্তী ধাপ")}
 }
}
@Composable private fun SettingRow(title:String,detail:String){Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(16.dp)).padding(16.dp)){Text(title,color=Color.White,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(4.dp));Text(detail,color=Muted,fontSize=12.sp)}}

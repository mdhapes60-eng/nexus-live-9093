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
 var activeChatId by remember{mutableStateOf(loadSessions(context).firstOrNull()?.id ?: newSession().id)}
 val tabs=listOf("Home","Chat","Voice","History","Settings")
 MaterialTheme(colorScheme=darkColorScheme(background=Ink,surface=Panel,primary=Violet,onBackground=Color.White,onSurface=Color.White)){
  Scaffold(containerColor=Ink,bottomBar={NavigationBar(containerColor=Panel){val icons=listOf(Icons.Default.Home,Icons.Default.Chat,Icons.Default.Mic,Icons.Default.History,Icons.Default.Settings)
   tabs.forEachIndexed{i,label->NavigationBarItem(selected=selected==i,onClick={selected=i},icon={Icon(icons[i],label)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Violet,selectedTextColor=Color.White,indicatorColor=Violet.copy(alpha=.18f),unselectedIconColor=Muted))}}}){padding->
   Box(Modifier.fillMaxSize().padding(padding)){when(selected){0->HomeScreen({selected=1},{selected=2});1->ChatScreen(context,activeChatId){val s=newSession();val all=loadSessions(context).toMutableList();all.add(0,s);saveSessions(context,all);activeChatId=s.id};2->VoiceScreen();3->HistoryScreen(context){id->activeChatId=id;selected=1};else->SettingsScreen(context)}}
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

private data class ChatLine(val role:String,val text:String,val time:Long=System.currentTimeMillis())
private data class ChatSession(val id:String,val title:String,val lines:List<ChatLine>,val updated:Long=System.currentTimeMillis())
private fun newSession()=ChatSession(java.util.UUID.randomUUID().toString(),"নতুন চ্যাট",emptyList())
private fun stamp(t:Long)=java.text.SimpleDateFormat("dd MMM, HH:mm",java.util.Locale("bn","BD")).format(java.util.Date(t))
private fun loadSessions(c:Context):List<ChatSession>{return try{val raw=c.getSharedPreferences("nexus_sessions",0).getString("data",null);if(raw!=null){val a=JSONArray(raw);(0 until a.length()).map{i->val o=a.getJSONObject(i);val x=o.optJSONArray("lines")?:JSONArray();ChatSession(o.getString("id"),o.optString("title","নতুন চ্যাট"),(0 until x.length()).map{n->val l=x.getJSONObject(n);ChatLine(l.optString("role"),l.optString("text"),l.optLong("time",System.currentTimeMillis()))},o.optLong("updated",System.currentTimeMillis()))}}else{val a=JSONArray(c.getSharedPreferences("nexus_chat",0).getString("lines","[]"));val l=(0 until a.length()).map{i->val o=a.getJSONObject(i);ChatLine(o.getString("role"),o.getString("text"))};if(l.isEmpty())emptyList() else listOf(ChatSession("legacy","আগের কথোপকথন",l))}}catch(_:Exception){emptyList()}}
private fun saveSessions(c:Context,s:List<ChatSession>){val a=JSONArray();s.take(40).forEach{v->val l=JSONArray();v.lines.takeLast(120).forEach{x->l.put(JSONObject().put("role",x.role).put("text",x.text).put("time",x.time))};a.put(JSONObject().put("id",v.id).put("title",v.title).put("updated",v.updated).put("lines",l))};c.getSharedPreferences("nexus_sessions",0).edit().putString("data",a.toString()).apply()}

@Composable private fun ChatScreen(context:Context,chatId:String,onNew:()->Unit){
 val sessions=remember{mutableStateListOf<ChatSession>().also{it.addAll(loadSessions(context))}}
 var active by remember(chatId){mutableStateOf(chatId)};LaunchedEffect(chatId){active=chatId}
 var draft by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var job by remember{mutableStateOf<Job?>(null)}
 var editIndex by remember{mutableIntStateOf(-1)};var editText by remember{mutableStateOf("")}
 val scope=rememberCoroutineScope();val current=sessions.firstOrNull{it.id==active}?:newSession()
 val lines=remember(active){mutableStateListOf<ChatLine>().also{it.addAll(current.lines)}}
 fun persist(){val title=lines.firstOrNull{it.role=="user"}?.text?.take(30)?.ifBlank{current.title}?:current.title;val s=ChatSession(active,title,lines.toList(),System.currentTimeMillis());val i=sessions.indexOfFirst{it.id==active};if(i>=0)sessions[i]=s else sessions.add(0,s);saveSessions(context,sessions.sortedByDescending{it.updated})}
 fun generate(prompt:String,addUser:Boolean){if(busy)return;error="";if(addUser)lines.add(ChatLine("user",prompt));lines.add(ChatLine("assistant",""));persist();busy=true;job=scope.launch{try{val provider=context.getSharedPreferences("nexus_settings",0).getString("provider","Auto")?:"Auto";val history=lines.dropLast(1).takeLast(10).joinToString("\n"){(if(it.role=="user")"User: " else "NEXUS: ")+it.text}.takeLast(8000);val answer=withContext(Dispatchers.IO){AiClient.askStreaming(context,provider,history){piece->android.os.Handler(android.os.Looper.getMainLooper()).post{if(lines.lastOrNull()?.role=="assistant")lines[lines.lastIndex]=lines.last().copy(text=lines.last().text+piece)}}};if(lines.lastOrNull()?.role=="assistant")lines[lines.lastIndex]=lines.last().copy(text=answer);persist()}catch(e:Exception){if(lines.lastOrNull()?.role=="assistant"&&lines.last().text.isBlank())lines.removeAt(lines.lastIndex);error=if(e is CancellationException)"উত্তর তৈরি থামানো হয়েছে।" else e.message?:"উত্তর পাওয়া যায়নি।";persist()}finally{busy=false;job=null}}}
 val list=androidx.compose.foundation.lazy.rememberLazyListState()
 LaunchedEffect(lines.size,lines.lastOrNull()?.text){if(lines.isNotEmpty())list.animateScrollToItem(lines.lastIndex)}
 Column(Modifier.fillMaxSize()){
  Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("NEXUS",color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Black,letterSpacing=3.sp);Text(current.title,color=Muted,fontSize=11.sp,maxLines=1)};TextButton(onClick=onNew){Icon(Icons.Default.Add,null,tint=Violet);Text("নতুন",color=Violet)}}
  LazyColumn(state=list,modifier=Modifier.weight(1f).fillMaxWidth().padding(horizontal=12.dp),contentPadding=PaddingValues(vertical=8.dp)){
   if(lines.isEmpty())item{Box(Modifier.fillMaxWidth().padding(top=80.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Forum,null,tint=Violet,modifier=Modifier.size(48.dp));Text("Nexus-এর সঙ্গে কথা শুরু করো",color=Color.White,fontWeight=FontWeight.Bold);Text("Settings-এ Gemini বা Groq API Key যোগ করো",color=Muted,fontSize=12.sp)}}}
   items(lines.size){i->val line=lines[i];Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=if(line.role=="user")Arrangement.End else Arrangement.Start){Column(Modifier.widthIn(max=310.dp).background(if(line.role=="user")Color(0xFF38245B) else Panel,RoundedCornerShape(18.dp)).padding(13.dp)){Text(if(line.role=="user")"তুমি" else "NEXUS",color=Violet,fontSize=10.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(4.dp));Text(line.text.ifBlank{if(busy&&i==lines.lastIndex)"উত্তর তৈরি হচ্ছে…" else ""},color=Color.White,fontSize=14.sp);Text(stamp(line.time),color=Muted,fontSize=9.sp);Row{if(line.text.isNotBlank())TextButton(onClick={val cb=context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager;cb.setPrimaryClip(android.content.ClipData.newPlainText("NEXUS",line.text))},contentPadding=PaddingValues(2.dp)){Text("কপি",color=Muted,fontSize=10.sp)};if(line.role=="user"&&!busy)TextButton(onClick={editIndex=i;editText=line.text},contentPadding=PaddingValues(2.dp)){Text("সম্পাদনা",color=Violet,fontSize=10.sp)};if(line.role=="assistant"&&i==lines.lastIndex&&!busy)TextButton(onClick={val p=lines.take(i).lastOrNull{it.role=="user"}?.text;if(p!=null){lines.removeAt(i);persist();generate(p,false)}},contentPadding=PaddingValues(2.dp)){Text("আবার তৈরি",color=Violet,fontSize=10.sp)}}}}
   }
   if(error.isNotBlank())item{Text(error,color=Color(0xFFFF8A8A),modifier=Modifier.padding(8.dp))}
  }
  Row(Modifier.fillMaxWidth().padding(10.dp).background(Panel,RoundedCornerShape(24.dp)).padding(7.dp),verticalAlignment=Alignment.CenterVertically){OutlinedTextField(value=draft,onValueChange={draft=it},modifier=Modifier.weight(1f),placeholder={Text("এখানে লিখো…",color=Muted)},maxLines=4,colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Violet,unfocusedBorderColor=Color.Transparent,focusedTextColor=Color.White,unfocusedTextColor=Color.White,cursorColor=Violet));if(busy)IconButton(onClick={AiClient.cancelCurrentStream();job?.cancel()}){Icon(Icons.Default.Stop,"Stop",tint=Color(0xFFFF8A8A))};IconButton(enabled=!busy&&draft.isNotBlank(),onClick={val p=draft.trim();draft="";generate(p,true)}){Icon(Icons.Default.Send,"Send",tint=Violet)}}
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

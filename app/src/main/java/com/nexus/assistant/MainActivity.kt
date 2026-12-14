package com.nexus.assistant
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

private val Ink=Color(0xFF0B0716); private val Panel=Color(0xFF171126); private val Violet=Color(0xFF9B6CFF); private val Muted=Color(0xFFB8AEC9)
class MainActivity:ComponentActivity(){override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{NexusApp()}}}
@Composable fun NexusApp(){
 var selected by remember{mutableIntStateOf(0)}; var message by remember{mutableStateOf("")}
 val tabs=listOf("Home","Chat","Voice","History","Settings")
 MaterialTheme(colorScheme=darkColorScheme(background=Ink,surface=Panel,primary=Violet,onBackground=Color.White,onSurface=Color.White)){
  Scaffold(containerColor=Ink,bottomBar={NavigationBar(containerColor=Panel){val icons=listOf(Icons.Default.Home,Icons.Default.Chat,Icons.Default.Mic,Icons.Default.History,Icons.Default.Settings)
   tabs.forEachIndexed{i,label->NavigationBarItem(selected=selected==i,onClick={selected=i},icon={Icon(icons[i],label)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Violet,selectedTextColor=Color.White,indicatorColor=Violet.copy(alpha=.18f),unselectedIconColor=Muted))}}}){padding->
   Box(Modifier.fillMaxSize().padding(padding)){when(selected){0->HomeScreen({selected=1},{selected=2});1->ChatScreen(message){message=it};2->VoiceScreen();3->SimpleScreen("তোমার কথোপকথন","পুরোনো চ্যাট এখানে সংরক্ষিত ও পুনরায় চালু করা যাবে।");else->SettingsScreen()}}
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
@Composable private fun ChatScreen(message:String,onMessage:(String)->Unit){Column(Modifier.fillMaxSize()){Header("AI CONVERSATION");Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Default.Forum,null,tint=Violet,modifier=Modifier.size(48.dp));Spacer(Modifier.height(12.dp));Text("Nexus-এর সঙ্গে কথা শুরু করো",color=Color.White,fontWeight=FontWeight.Bold);Text("তোমার মেসেজ এখানে দেখা যাবে",color=Muted,fontSize=12.sp)}}
 Row(Modifier.fillMaxWidth().padding(12.dp).background(Panel,RoundedCornerShape(24.dp)).padding(8.dp),verticalAlignment=Alignment.CenterVertically){OutlinedTextField(value=message,onValueChange=onMessage,modifier=Modifier.weight(1f),placeholder={Text("এখানে লিখো…",color=Muted)},maxLines=4,colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=Violet,unfocusedBorderColor=Color.Transparent,focusedTextColor=Color.White,unfocusedTextColor=Color.White,cursorColor=Violet));IconButton(onClick={}){Icon(Icons.Default.Send,"Send",tint=Violet)}}}}
@Composable private fun VoiceScreen(){Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){Header("LIVE VOICE • BENGALI");Spacer(Modifier.weight(1f));Box(Modifier.size(180.dp).background(Brush.radialGradient(listOf(Violet.copy(alpha=.65f),Color(0xFF321A5C),Ink)),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.GraphicEq,null,tint=Color.White,modifier=Modifier.size(76.dp))};Spacer(Modifier.height(22.dp));Text("লাইভ কথোপকথন",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold);Text("ভয়েস ইঞ্জিন সংযোগের অপেক্ষায়",color=Muted,fontSize=13.sp);Spacer(Modifier.weight(1f));Button(onClick={},colors=ButtonDefaults.buttonColors(containerColor=Violet),modifier=Modifier.padding(bottom=36.dp)){Icon(Icons.Default.Mic,null);Spacer(Modifier.width(8.dp));Text("ভয়েস চালু")}}}
@Composable private fun SettingsScreen(){LazyColumn(Modifier.fillMaxSize()){item{Header("CONTROL YOUR AI")};item{SettingRow("AI Providers & API Keys","Gemini, OpenAI, Groq, Claude, Grok")};item{SettingRow("Voice & Wake Word","Hey Nexus, voice selection and live mode")};item{SettingRow("Phone Control & Permissions","Accessibility, screen capture and privacy")};item{SettingRow("Creative Studio","Image, video, text and code tools")};item{SettingRow("GitHub & Build Center","Connect repository and build APKs")};item{SettingRow("Social Media Accounts","Authorized account connections")};item{SettingRow("Privacy & Security","Permission dashboard and activity log")}}}
@Composable private fun SettingRow(title:String,detail:String){Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp).background(Panel,RoundedCornerShape(16.dp)).padding(16.dp)){Text(title,color=Color.White,fontWeight=FontWeight.SemiBold);Spacer(Modifier.height(4.dp));Text(detail,color=Muted,fontSize=12.sp)}}
@Composable private fun SimpleScreen(title:String,detail:String){Column(Modifier.fillMaxSize()){Header("YOUR PERSONAL AI UNIVERSE");Text(title,color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(22.dp));Text(detail,color=Muted,modifier=Modifier.padding(horizontal=22.dp))}}

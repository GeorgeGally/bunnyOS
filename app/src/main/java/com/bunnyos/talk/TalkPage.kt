package com.bunnyos.talk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.work.WorkManager
import com.bunnyos.alarms.AlarmPlaybackService
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private val cream=Color(0xFFFAF3E8)
private val ink=Color(0xFF40373E)
private val muted=Color(0xFF7C6D74)
private val pink=Color(0xFFE9C4D7)
private val blue=Color(0xFFC8DDEA)
private val green=Color(0xFFD3E2C6)

private class TalkAudio(private val context:Context){
    private var recorder:MediaRecorder?=null
    private var raw:File?=null
    private var player:MediaPlayer?=null
    private var playedFile:File?=null
    private val manager=context.getSystemService(AudioManager::class.java)
    private var focus:AudioFocusRequest?=null
    private var startAt=0L
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private fun acquireFocus(onLoss:()->Unit):Boolean{
        releaseFocus()
        val f=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change->if(change<0)onLoss() }.build()
        return if(manager.requestAudioFocus(f)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED){focus=f;true}else false
    }
    private fun releaseFocus(){focus?.let{manager.abandonAudioFocusRequest(it)};focus=null}
    @Suppress("DEPRECATION")
    fun start(onLoss:()->Unit):Boolean {
        cancel()
        if(!acquireFocus(onLoss))return false
        return try{
            val f=File.createTempFile("bunnytalk-raw-",".m4a",context.cacheDir);raw=f
            val r=if(Build.VERSION.SDK_INT>=31)MediaRecorder(context)else MediaRecorder();recorder=r
            r.setAudioSource(MediaRecorder.AudioSource.MIC);r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);r.setAudioChannels(1);r.setAudioSamplingRate(24000)
            r.setAudioEncodingBitRate(48000);r.setOutputFile(f.absolutePath);r.prepare();r.start();startAt=SystemClock.elapsedRealtime();true
        }catch(_:Exception){cancel();false}
    }
    fun finish():ByteArray?{
        val r=recorder?:return null;val f=raw;recorder=null;raw=null
        return try{r.stop();if(SystemClock.elapsedRealtime()-startAt>=400&&f!=null&&f.length() in 1L..2097152L)f.readBytes()else null}
        catch(_:Exception){null}finally{runCatching{r.release()};f?.delete();releaseFocus()}
    }
    fun cancel(){recorder?.let{runCatching{it.stop()};runCatching{it.release()}};recorder=null;raw?.delete();raw=null;stopPlayer()}
    fun stopPlayer(){player?.let{runCatching{it.release()}};player=null;playedFile?.delete();playedFile=null;releaseFocus()}
    fun play(bytes:ByteArray,ended:()->Unit,failed:()->Unit){
        cancel()
        if(!acquireFocus{stopPlayer();failed()}){failed();return}
        try{
            val file=File.createTempFile("bunnytalk-play-",".m4a",context.cacheDir);playedFile=file;file.writeBytes(bytes)
            val p=MediaPlayer();player=p;p.setAudioAttributes(attrs);p.setDataSource(file.absolutePath)
            p.setOnCompletionListener{if(player===p){stopPlayer();ended()}}
            p.setOnErrorListener{_,_,_->stopPlayer();failed();true}
            p.setOnPreparedListener{if(player===it)it.start()}
            p.prepareAsync()
        }catch(_:Exception){stopPlayer();failed()}
    }
}
private data class TalkNote(val id:String,val sender:String,val recipients:String,val duration:Int,val receipt:String,val received:Boolean,val listened:Boolean)
private fun notesFrom(raw:String?):List<TalkNote> = runCatching {
    val rows=JSONObject(raw?:"{\"messages\":[]}").getJSONArray("messages")
    (0 until rows.length()).mapNotNull{i->
        val n=rows.getJSONObject(i);if(n.getLong("expires")<=System.currentTimeMillis())return@mapNotNull null
        val rs=n.getJSONArray("receipts");val recipients=n.getJSONArray("recipients")
        val dest=(0 until recipients.length()).joinToString(" + "){name(recipients.getString(it))}
        val receipt=(0 until rs.length()).joinToString(" · "){j->val v=rs.getJSONObject(j);name(v.getString("recipient"))+": "+when{!v.isNull("listened")->"Listened";!v.isNull("received")->"Received";else->"Sent"}}
        TalkNote(n.getString("id"),n.getString("sender"),dest,n.getInt("durationMs"),receipt,rs.length()>0&&!rs.getJSONObject(0).isNull("received"),rs.length()>0&&!rs.getJSONObject(0).isNull("listened"))
    }
}.getOrDefault(emptyList())
private fun name(id:String)=when(id){"parent-a"->"Dad";"parent-b"->"Mum";else->"You"}
@Composable private fun Words(value:String,size:Int=13,color:Color=ink,bold:Boolean=false){
    BasicText(value,style=TextStyle(color=color,fontSize=size.sp,fontWeight=if(bold)FontWeight.SemiBold else FontWeight.Normal,textAlign=TextAlign.Center))
}
@Composable private fun Pill(value:String,color:Color=Color.White,enabled:Boolean=true,action:()->Unit){
    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(color).clickable(enabled=enabled,onClick=action).padding(horizontal=12.dp,vertical=8.dp),contentAlignment=Alignment.Center){Words(value,12,bold=true)}
}
@Composable
internal fun TalkPage(ctx:PageContext){
    val activity=LocalActivity.current as ComponentActivity
    val context=activity.applicationContext
    val store=remember(context){TalkStore(context)}
    val audio=remember(context){TalkAudio(context)}
    val scope=rememberCoroutineScope()
    val view=LocalView.current
    var identity by remember{mutableStateOf(store.identity())}
    var notes by remember{mutableStateOf(notesFrom(store.snapshot()))}
    var recipient by remember{mutableStateOf("parent-a")}
    var inbox by remember{mutableStateOf(false)}
    var challenge by remember{mutableStateOf<TalkChallenge?>(null)}
    var leftSec by remember{mutableIntStateOf(0)}
    var recording by remember{mutableStateOf(false)}
    var holdMode by remember{mutableStateOf(false)}
    var draft by remember{mutableStateOf<ByteArray?>(null)}
    var elapsed by remember{mutableIntStateOf(0)}
    var busy by remember{mutableStateOf(false)}
    var pending by remember{mutableIntStateOf(store.ids().size)}
    var failed by remember{mutableIntStateOf(store.ids().count(store::failed))}
    var status by remember{mutableStateOf("")}
    var deleteNote by remember{mutableStateOf<String?>(null)}
    var generation by remember{mutableIntStateOf(0)}
    var resumed by remember{mutableStateOf(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    val alarm=AlarmPlaybackService.ringing
    val focused by TalkSignals.focused.collectAsState()
    val revision by TalkSignals.revision.collectAsState()
    val available=ctx.active&&resumed&&focused&&alarm==null
    val activeNow by rememberUpdatedState(available)
    val notify=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted->status=if(granted)"Notifications allowed" else "Notifications off";TalkJobs.push(context)}
    val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->status=if(granted)"Tap or hold to talk" else "Microphone not allowed"}
    fun cancel(){generation++;audio.cancel();recording=false;draft=null;deleteNote=null;elapsed=0}
    fun refresh(){
        val who=store.identity();identity=who;pending=store.ids().size;failed=store.ids().count(store::failed)
        if(who==null){notes=emptyList();return}
        if(busy)return
        busy=true;val g=generation
        scope.launch{
            try{
                val raw=withContext(Dispatchers.IO){
                    val value=String(TalkApi.request("messages",who.token),Charsets.UTF_8)
                    store.snapshot(value,who.id);value
                }
                if(g==generation&&activeNow&&store.identity()?.id==who.id){
                    notes=notesFrom(raw);notes.filter{it.sender!="child"&&!it.received}.forEach{TalkJobs.receipt(context,it.id,"received",who.id)}
                    if(failed>0)status="Some notes not sent" else if(status.startsWith("Offline"))status=""
                }
            }catch(e:TalkHttp){if(e.status==401){withContext(Dispatchers.IO){if(store.identity()?.id==who.id)store.clear()};identity=store.identity();notes=emptyList();status="Ask a parent to reconnect"}else status="Offline · saved notes stay"}
            catch(_:Exception){status="Offline · saved notes stay"}finally{busy=false}
        }
    }
    fun queue(bytes:ByteArray,to:String){
        if(!activeNow)return
        draft=null;status="Saving…"
        scope.launch{
            try{
                val id=withContext(Dispatchers.IO){store.save(bytes,to)}
                TalkJobs.send(context,id);pending=store.ids().size;status="Waiting to send"
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            }catch(_:Exception){status="Could not save note"}
        }
    }
    fun stopCapture(send:Boolean){
        if(!recording)return;recording=false
        val bytes=audio.finish();elapsed=0
        if(bytes==null){status="Try a longer message";return}
        if(!activeNow)return
        if(send)queue(bytes,recipient)else{draft=bytes;status="Ready to send"}
    }
    fun begin(hold:Boolean):Boolean{
        if(!activeNow||identity==null||recording||draft!=null)return false
        if(activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){mic.launch(Manifest.permission.RECORD_AUDIO);return false}
        val ok=audio.start{recording=false;audio.cancel();status="Audio interrupted"}
        if(ok){recording=true;holdMode=hold;elapsed=0;status="Listening";view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)}
        else status="Microphone unavailable"
        return ok
    }
    LaunchedEffect(recording){
        if(recording){val start=SystemClock.elapsedRealtime();while(recording){elapsed=((SystemClock.elapsedRealtime()-start)/1000).toInt();if(elapsed>=30){stopCapture(false);break};delay(200)}}
    }
    LaunchedEffect(available){
        if(available){TalkJobs.resume(context);TalkJobs.push(context);refresh()}else cancel()
    }
    LaunchedEffect(challenge?.id,available){
        val c=challenge?:return@LaunchedEffect
        if(!available){challenge=null;return@LaunchedEffect}
        val end=SystemClock.elapsedRealtime()+c.ttlMs;var lastPoll=0L
        while(true){
            val now=SystemClock.elapsedRealtime();val left=end-now
            if(left<=0){challenge=null;status="Code expired";break}
            leftSec=((left+999)/1000).toInt()
            if(now-lastPoll>=2000){
                lastPoll=now
                try{
                    when(val r=withContext(Dispatchers.IO){TalkApi.poll(c).also{if(it is TalkPoll.Paired)store.setIdentity(it.identity)}}){
                        is TalkPoll.Paired->{identity=r.identity;challenge=null;status="Paired";TalkJobs.push(context);refresh()
                            if(Build.VERSION.SDK_INT>=33&&activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                            break}
                        TalkPoll.Locked->{challenge=null;status="Too many wrong tries";break}
                        is TalkPoll.Waiting->{}
                    }
                }catch(e:TalkHttp){if(e.status==404){challenge=null;status="Code expired";break}else if(e.status==429){delay(4000)}}
                catch(_:Exception){}
            }
            delay(500)
        }
    }
    LaunchedEffect(revision,available){if(available&&revision>0)refresh()}
    LaunchedEffect(available,identity?.id){
        if(available&&identity!=null){
            WorkManager.getInstance(context).getWorkInfosByTagFlow(TalkJobs.TAG).collect{
                val count=store.ids().size;val old=pending;pending=count;failed=store.ids().count(store::failed)
                if(old>count){status="Sent";refresh()}
            }
        }
    }
    DisposableEffect(activity){
        val observer=LifecycleEventObserver{_,event->
            when(event){Lifecycle.Event.ON_RESUME->resumed=true;Lifecycle.Event.ON_PAUSE,Lifecycle.Event.ON_STOP->{resumed=false;cancel()};else->{}}
        }
        activity.lifecycle.addObserver(observer);onDispose{activity.lifecycle.removeObserver(observer);audio.cancel()}
    }
    Box(Modifier.fillMaxSize().background(cream),contentAlignment=Alignment.Center){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=23.dp,vertical=18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
            Words("BUNNY TALK",10,muted,true)
            if(!TalkApi.configured()){Spacer(Modifier.height(12.dp));Words("Family setup needed",17,bold=true);Words("Ask a parent",12,muted);return@Column}
            if(identity==null){
                val c=challenge
                if(c==null){
                    Words("Pair with family",16,bold=true)
                    Spacer(Modifier.height(10.dp))
                    Pill("Pair",pink,!busy){
                        busy=true;status=""
                        scope.launch{try{challenge=withContext(Dispatchers.IO){TalkApi.challenge()}}
                        catch(e:TalkHttp){status=if(e.status==429)"Try again in a few minutes" else "Could not get a code"}
                        catch(_:Exception){status="Offline"}finally{busy=false}}
                    }
                }else{
                    Words(c.code.substring(0,3)+" "+c.code.substring(3),34,bold=true)
                    Words("%d:%02d".format(leftSec/60,leftSec%60),13,muted)
                    Words("Enter it on a parent phone",11,muted)
                    Spacer(Modifier.height(10.dp))
                    Pill("Cancel"){challenge=null;status=""}
                }
            }else if(inbox){
                Words("Voice notes",17,bold=true);Pill("Talk",pink){inbox=false;audio.cancel()}
                Pill("Refresh",Color.White,!busy){refresh()}
                notes.take(30).forEach{note->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color.White).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Words(if(note.sender=="child")"To "+note.recipients else "From "+name(note.sender),12,bold=true)
                        Words((note.duration/1000.0).toInt().coerceAtLeast(1).toString()+" sec",10,muted)
                        if(note.sender=="child")Words(note.receipt,10,muted)
                        Pill("▶ Play",green,!busy&&!recording){
                            val who=identity?:return@Pill;val g=generation;busy=true
                            scope.launch{try{
                                val bytes=withContext(Dispatchers.IO){TalkApi.request("messages/"+note.id+"/audio",who.token)}
                                if(activeNow&&g==generation&&inbox)audio.play(bytes,{if(note.sender!="child"){TalkJobs.receipt(context,note.id,"listened",who.id);notes=notes.map{if(it.id==note.id)it.copy(listened=true)else it}};status="Listened"},{status="Playback unavailable"})
                            }catch(_:Exception){status="Unable to play offline"}finally{busy=false}}
                        }
                        if(note.sender=="child"){
                            if(deleteNote==note.id){
                                Words("Delete for everyone?",10,muted)
                                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                    Pill("Yes",pink,!busy){val who=identity?:return@Pill;busy=true;deleteNote=null;scope.launch{try{withContext(Dispatchers.IO){TalkApi.request("messages/"+note.id,who.token,"DELETE")};notes=notes.filterNot{it.id==note.id};status="Deleted"}catch(_:Exception){status="Unable to delete offline"}finally{busy=false;refresh()}}}
                                    Pill("No"){deleteNote=null}
                                }
                            }else Pill("Delete",Color.White,!busy){deleteNote=note.id}
                        }
                    }
                }
                if(notes.isEmpty())Words("No messages yet",12,muted)
            }else{
                Words("Who to?",17,bold=true)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){Pill("Dad",if(recipient=="parent-a")blue else Color.White,!recording&&draft==null){recipient="parent-a"};Pill("Mum",if(recipient=="parent-b")pink else Color.White,!recording&&draft==null){recipient="parent-b"}}
                Pill("Both",if(recipient=="parent-a,parent-b")green else Color.White,!recording&&draft==null){recipient="parent-a,parent-b"}
                val label=if(recording)"$elapsed" else "●"
                val beginNow by rememberUpdatedState<(Boolean)->Boolean>({begin(it)})
                val stopNow by rememberUpdatedState<(Boolean)->Unit>({stopCapture(it)})
                val cancelNow by rememberUpdatedState<()->Unit>({cancel()})
                Box(Modifier.size(52.dp).clip(CircleShape).background(if(recording)Color(0xFFE7A8B5)else pink)
                    .semantics{contentDescription="Hold to record and release to send"}
                    .pointerInput(Unit){detectTapGestures(onPress={
                        if(beginNow(true)){try{if(tryAwaitRelease())stopNow(true)else cancelNow()}catch(e:Exception){cancelNow();throw e}}
                    })},contentAlignment=Alignment.Center){Words(label,23,bold=true)}
                if(draft!=null){Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){Pill("Send",green){draft?.let{queue(it,recipient)}};Pill("Discard"){draft=null;status=""}}}
                else Pill(if(recording&&!holdMode)"Stop" else "Tap to record",Color.White,!recording||!holdMode){if(recording)stopCapture(false)else begin(false)}
                Pill("Inbox"+if(notes.any{it.sender!="child"&&!it.listened})" •" else "",green,!recording&&draft==null){inbox=true;refresh()}
                if(pending>0)Words("$pending queued",11,muted)
                if(failed>0){Pill("Discard failed",Color.White){store.ids().filter(store::failed).forEach(store::remove);pending=store.ids().size;failed=0;status="Failed notes discarded"}}
            }
            if(status.isNotBlank())Words(status,11,muted)
            Spacer(Modifier.height(10.dp))
        }
    }
}

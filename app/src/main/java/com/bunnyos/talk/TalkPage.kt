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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CancellationException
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
import com.bunnyos.alarms.TimerRingService
import com.bunnyos.BuildConfig
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    private var ready=false
    private var boost:android.media.audiofx.LoudnessEnhancer?=null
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
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);r.setAudioChannels(1);r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(96000);r.setOutputFile(f.absolutePath);r.prepare();r.start();startAt=SystemClock.elapsedRealtime();true
        }catch(_:Exception){cancel();false}
    }
    fun level():Float=runCatching{(recorder?.maxAmplitude?:0)/16000f}.getOrDefault(0f).coerceIn(0f,1f)
    fun finish():ByteArray?{
        val r=recorder?:return null;val f=raw;recorder=null;raw=null
        return try{r.stop();if(SystemClock.elapsedRealtime()-startAt>=400&&f!=null&&f.length() in 1L..2097152L)f.readBytes()else null}
        catch(_:Exception){null}finally{runCatching{r.release()};f?.delete();releaseFocus()}
    }
    fun pause(){if(!ready)return;player?.let{runCatching{if(it.isPlaying)it.pause()}}}
    fun resume(){player?.let{runCatching{if(!it.isPlaying)it.start()}}}
    /** Position and length of what is playing, in ms; null before it is prepared. */
    fun clock():Pair<Int,Int>?{val p=player?:return null;if(!ready)return null;return runCatching{val d=p.duration;if(d>0)p.currentPosition to d else null}.getOrNull()}
    fun cancel(){recorder?.let{runCatching{it.stop()};runCatching{it.release()}};recorder=null;raw?.delete();raw=null;stopPlayer()}
    fun stopPlayer(){boost?.let{runCatching{it.release()}};boost=null;player?.let{runCatching{it.release()}};player=null;playedFile?.delete();playedFile=null;releaseFocus()}
    fun play(bytes:ByteArray,gainDb:Float,ended:()->Unit,failed:()->Unit){
        cancel()
        if(!acquireFocus{stopPlayer();failed()}){failed();return}
        try{
            val file=File.createTempFile("bunnytalk-play-",null,context.cacheDir);playedFile=file;file.writeBytes(bytes)
            ready=false;val p=MediaPlayer();player=p;p.setAudioAttributes(attrs);p.setVolume(1f,1f);p.setDataSource(file.absolutePath)
            boost=if(gainDb>0f)runCatching{android.media.audiofx.LoudnessEnhancer(p.audioSessionId).apply{setTargetGain((gainDb.coerceAtMost(TalkEnvelope.MAX_GAIN_DB)*100).toInt());enabled=true}}.getOrNull() else null
            p.setOnCompletionListener{if(player===p){stopPlayer();ended()}}
            p.setOnErrorListener{_,_,_->stopPlayer();failed();true}
            p.setOnPreparedListener{if(player===it){ready=true;it.start()}}
            p.prepareAsync()
        }catch(_:Exception){stopPlayer();failed()}
    }
}
internal data class TalkNote(val id:String,val sender:String,val recipients:String,val duration:Int,val receipt:String,val received:Boolean,val listened:Boolean,val created:Long=0L)
private fun notesFrom(raw:String?):List<TalkNote> = runCatching {
    val rows=JSONObject(raw?:"{\"messages\":[]}").getJSONArray("messages")
    (0 until rows.length()).mapNotNull{i->
        val n=rows.getJSONObject(i);if(n.getLong("expires")<=System.currentTimeMillis())return@mapNotNull null
        val rs=n.getJSONArray("receipts");val recipients=n.getJSONArray("recipients")
        val dest=(0 until recipients.length()).joinToString(" + "){name(recipients.getString(it))}
        val receipt=(0 until rs.length()).joinToString(" · "){j->val v=rs.getJSONObject(j);name(v.getString("recipient"))+": "+when{!v.isNull("listened")->"Listened";!v.isNull("received")->"Received";else->"Sent"}}
        TalkNote(n.getString("id"),n.getString("sender"),dest,n.getInt("durationMs"),receipt,rs.length()>0&&!rs.getJSONObject(0).isNull("received"),rs.length()>0&&!rs.getJSONObject(0).isNull("listened"),n.optLong("created",0L))
    }
}.getOrDefault(emptyList())
internal object TalkNet {
    fun connected(context:android.content.Context):Boolean = runCatching{
        val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
    }.getOrDefault(false)
}
private fun name(id:String)=TalkNoticeLogic.name(id)?:"You"
private const val SENT_MS=1800L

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
    val recipient=TALK_RECIPIENTS
    var sentAt by remember{mutableLongStateOf(0L)}
    var playingId by remember{mutableStateOf<String?>(null)}
    var paused by remember{mutableStateOf(false)}
    var progress by remember{mutableFloatStateOf(0f)}
    var queue by remember{mutableStateOf(emptyList<TalkNote>())}
    var qIndex by remember{mutableIntStateOf(0)}
    var queueJob by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val heard=remember{HashSet<String>()}
    val envs=remember{mutableStateMapOf<String,List<Float>>()}
    var levels by remember{mutableStateOf(emptyList<Float>())}
    var t by remember{mutableFloatStateOf(0f)}
    var inbox by remember{mutableStateOf(false)}
    var challenge by remember{mutableStateOf<TalkChallenge?>(null)}
    var leftSec by remember{mutableIntStateOf(0)}
    var recording by remember{mutableStateOf(false)}
    var holdMode by remember{mutableStateOf(false)}
    var sentId by remember{mutableStateOf<String?>(null)}
    var slideAway by remember{mutableStateOf(false)}
    var elapsed by remember{mutableIntStateOf(0)}
    var busy by remember{mutableStateOf(false)}
    var pending by remember{mutableIntStateOf(store.ids().size)}
    var failed by remember{mutableIntStateOf(store.ids().count(store::failed))}
    var status by remember{mutableStateOf("")}
    var deleteNote by remember{mutableStateOf<String?>(null)}
    var generation by remember{mutableIntStateOf(0)}
    var resumed by remember{mutableStateOf(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    val ringing=AlarmPlaybackService.ringing!=null||TimerRingService.state.audible
    val focused by TalkSignals.focused.collectAsState()
    val revision by TalkSignals.revision.collectAsState()
    val available=ctx.active&&resumed&&focused&&!ringing
    val activeNow by rememberUpdatedState(available)
    // the splash greets every arrival, then makes way by itself (a tap hurries it); a tap on the home sign goes straight to the message
    var started by remember{mutableStateOf(false)}
    LaunchedEffect(ctx.active){
        if(!ctx.active)started=false
        else if(!started){if(!TalkUnread.playFirst.value)delay(com.bunnyos.alarms.SPLASH_MS);started=true}
    }
    val notify=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted->status=if(granted)"Notifications allowed" else "Notifications off";TalkJobs.push(context)}
    val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->status=if(granted)"Hold to talk" else "Microphone not allowed"}
    fun stopQueue(){queueJob?.cancel();queueJob=null;queue=emptyList();audio.stopPlayer();playingId=null;paused=false;progress=0f}
    fun cancel(){generation++;stopQueue();audio.cancel();recording=false;slideAway=false;deleteNote=null;elapsed=0}
    fun prefetch(who:TalkIdentity,list:List<TalkNote>){
        scope.launch(Dispatchers.IO){
            val want=(list.filter{it.sender!="child"&&!it.listened}+list.sortedByDescending{it.created}.take(10)).distinct().take(TalkQueue.KEEP).plus(TalkQueue.own(list).take(TalkQueue.KEEP)).distinct()
            want.filter{store.audio(it.id)==null}.forEach{n->
                runCatching{if(store.identity()?.id==who.id)store.saveAudio(n.id,TalkApi.request("messages/"+n.id+"/audio",who.token))}
            }
            list.forEach{n->
                if(store.envelope(n.id)==null)store.audio(n.id)?.let{b->TalkEnvelope.compute(context,b)?.let{(e,g)->runCatching{store.saveEnvelope(n.id,e,g)}}}
            }
            store.trimAudio(TalkQueue.audioToKeep(list))
            val got=list.mapNotNull{n->store.envelope(n.id)?.let{n.id to it}}
            withContext(Dispatchers.Main){got.forEach{envs[it.first]=it.second}}
        }
    }
    fun refresh(){
        val who=store.identity();identity=who;pending=store.ids().size;failed=store.ids().count(store::failed)
        if(who==null){notes=emptyList();return}
        if(busy)return
        busy=true;val g=generation
        scope.launch{
            try{
                val raw=withContext(Dispatchers.IO){
                    val asked=System.currentTimeMillis();val value=String(TalkApi.request("messages",who.token),Charsets.UTF_8)
                    check(TalkInboxSync.apply(context,store,who,value,asked,signal=false)){"not a messages list"};com.bunnyos.voice.VoiceSettings.sync(context);com.bunnyos.game.GamesCurfew.sync(context);com.bunnyos.occasions.OccasionWorld.sync(context);value
                }
                if(g==generation&&activeNow&&store.identity()?.id==who.id){
                    notes=notesFrom(raw);notes.filter{it.sender!="child"&&!it.received}.forEach{TalkJobs.receipt(context,it.id,"received",who.id)};prefetch(who,notes)
                    if(failed>0)status="Some notes not sent" else if(status.startsWith("Offline"))status=""
                }
            }catch(e:TalkHttp){if(e.status==401){withContext(Dispatchers.IO){store.forget(who.id)};identity=store.identity();notes=emptyList();com.bunnyos.voice.VoiceSettings.changed()}else status="Offline · saved notes stay"}
            catch(_:Exception){status="Offline · saved notes stay"}finally{busy=false}
        }
    }
    fun queue(bytes:ByteArray,to:String){
        if(!activeNow)return
        status="Saving…"
        scope.launch{
            try{
                val id=withContext(Dispatchers.IO){store.save(bytes,to)}
                TalkJobs.send(context);pending=store.ids().size;sentId=id;sentAt=SystemClock.elapsedRealtime();status=""
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            }catch(_:Exception){status="Could not save note"}
        }
    }
    fun stopCapture(send:Boolean){
        if(!recording)return;recording=false;slideAway=false
        val bytes=audio.finish();elapsed=0
        if(bytes==null){status="Hold a little longer";return}
        if(!activeNow)return
        if(send)queue(bytes,recipient)else status="Cancelled"
    }
    fun begin(hold:Boolean):Boolean{
        if(!activeNow||identity==null||recording)return false
        if(activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){mic.launch(Manifest.permission.RECORD_AUDIO);return false}
        stopQueue()
        val ok=audio.start{recording=false;audio.cancel();status="Audio interrupted"}
        if(ok){recording=true;holdMode=hold;elapsed=0;status="Listening";view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)}
        else status="Microphone unavailable"
        return ok
    }
    LaunchedEffect(recording){
        if(recording){val start=SystemClock.elapsedRealtime();while(recording){elapsed=((SystemClock.elapsedRealtime()-start)/1000).toInt();if(elapsed>=30){stopCapture(true);break};delay(200)}}
    }
    LaunchedEffect(sentId){val id=sentId;if(id!=null){delay(SENT_MS);if(sentId==id)sentId=null}}
    LaunchedEffect(available){
        if(available){TalkJobs.send(context);TalkJobs.push(context);refresh()}else cancel()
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
                        is TalkPoll.Paired->{identity=r.identity;challenge=null;status="Paired";pending=store.ids().size;TalkJobs.send(context);TalkJobs.push(context);refresh()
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
    LaunchedEffect(notes){val got=withContext(Dispatchers.IO){notes.filter{it.id !in envs}.mapNotNull{n->store.envelope(n.id)?.let{n.id to it}}};got.forEach{envs[it.first]=it.second}}
    LaunchedEffect(revision,available){if(available&&revision>0)refresh()}
    // no push on every watch: ask again while the page is on show, never while hidden or the screen is off
    LaunchedEffect(available,identity?.id){
        while(available&&identity!=null){delay(TalkSync.POLL_MS);refresh()}
    }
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
            when(event){Lifecycle.Event.ON_RESUME->resumed=true;Lifecycle.Event.ON_PAUSE,Lifecycle.Event.ON_STOP->{resumed=false;cancel();sentId=null};else->{}}
        }
        activity.lifecycle.addObserver(observer);onDispose{activity.lifecycle.removeObserver(observer);audio.cancel()}
    }
    fun envAt(id:String?,p:Float):Float{val e=id?.let{envs[it]}?:return 1f;return .35f+.65f*e[(p*(e.size-1)).toInt().coerceIn(0,e.size-1)]}
    fun markHeard(note:TalkNote){
        val who=identity?:return
        if(note.sender=="child"||!heard.add(note.id))return
        TalkJobs.receipt(context,note.id,"listened",who.id);TalkUnread.listened(store,note.id);TalkAlert.cancel(context,note.id);notes=notes.map{if(it.id==note.id)it.copy(listened=true)else it}
    }
    /** Plays [list] from [from] back to back; audio is read from the cache first so it starts at once, and a failed fetch is retried quietly. */
    fun playQueue(list:List<TalkNote>,from:Int=0){
        val who=identity?:return
        if(list.isEmpty())return
        stopQueue();queue=list;qIndex=from
        val g=generation
        queueJob=scope.launch{
            var i=from
            while(i in list.indices){
                val note=list[i];qIndex=i;progress=0f;paused=false
                var bytes=withContext(Dispatchers.IO){store.audio(note.id)}
                var tries=0
                while(bytes==null&&tries<3&&isActive){
                    bytes=try{withContext(Dispatchers.IO){TalkApi.request("messages/"+note.id+"/audio",who.token).also{runCatching{store.saveAudio(note.id,it)}}}}catch(_:Exception){null}
                    if(bytes==null){tries++;status="Playback unavailable";delay(1500)}
                }
                if(bytes==null||!activeNow||g!=generation){stopQueue();return@launch}
                val done=kotlinx.coroutines.CompletableDeferred<Boolean>()
                playingId=note.id
                val loud=withContext(Dispatchers.IO){runCatching{TalkEnvelope.louder(context,bytes)}.getOrNull()}
                val gain=if(loud!=null)0f else withContext(Dispatchers.IO){store.gainDb(note.id)}
                if(!activeNow||g!=generation){stopQueue();return@launch}
                audio.play(loud?:bytes,gain,{done.complete(true)},{done.complete(false)})
                if(!done.await()){stopQueue();status="Playback unavailable";return@launch}
                markHeard(note)
                val next=TalkQueue.step(list.size,i,1)
                if(next==null){stopQueue();return@launch}
                playingId=null;progress=0f
                delay(250);view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                i=next
            }
        }
    }
    // the home Friend's sign was tapped: play what is unheard as soon as the page is up and the notes are known
    val signTapped by TalkUnread.playFirst.collectAsState()
    var autoPlay by remember{mutableStateOf(false)}
    LaunchedEffect(signTapped,available){if(signTapped&&available){TalkUnread.playFirst.value=false;autoPlay=identity!=null;if(autoPlay)refresh()}}
    LaunchedEffect(autoPlay,notes,available){
        if(!autoPlay||!available)return@LaunchedEffect
        val unheard=TalkQueue.unread(notes)
        // straight to the voice message: its own screen, playing
        if(unheard.isNotEmpty()){autoPlay=false;inbox=true;playQueue(unheard)}else{delay(8000);autoPlay=false}
    }
    fun skipBy(delta:Int){
        val list=queue;if(list.isEmpty()||playingId==null)return
        val next=TalkQueue.step(list.size,qIndex,delta)
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if(next==null)stopQueue() else playQueue(list,next)
    }
    fun togglePause(){
        if(playingId==null)return
        if(paused){audio.resume();paused=false}else{audio.pause();paused=true}
    }
    fun playFrom(note:TalkNote){
        if(playingId==note.id){togglePause();return}
        playQueue(if(note.sender=="child")listOf(note) else TalkQueue.from(notes,note.id))
    }
    val unread=oldestUnread(notes)
    val unreadCount=TalkQueue.unread(notes).size
    val demo by produceState<String?>(null){if(BuildConfig.DEBUG)while(true){value=runCatching{File(context.filesDir,"talk-demo").readText().trim()}.getOrNull();delay(400)}}
    val animate=available&&(recording||sentId!=null||unread!=null||playingId!=null||pending>failed)||demo!=null
    LaunchedEffect(animate){while(animate){withFrameNanos{t=it/1e9f}}}
    LaunchedEffect(recording,playingId!=null,paused,available){levels=emptyList();while(available&&(recording||(playingId!=null&&!paused))){val v=if(recording)audio.level() else Grille.playbackLevel(SystemClock.elapsedRealtime()/1000f)*envAt(playingId,progress);levels=(levels+v).takeLast(30)
        val pid=playingId;val c=if(pid!=null)audio.clock() else null
        if(pid!=null&&c!=null){progress=(c.first/c.second.toFloat()).coerceIn(0f,1f);if(TalkQueue.heard(c.first,c.second,false))notes.firstOrNull{it.id==pid}?.let(::markHeard)}
        delay(70)}}
    LaunchedEffect(status){if(status.isNotBlank()){delay(3500);status=""}}
    val awayPx=with(LocalDensity.current){48.dp.toPx()}
    val swipePx=with(LocalDensity.current){32.dp.toPx()}
    val openNow by rememberUpdatedState<()->Unit>({if(identity!=null&&!inbox){inbox=true;refresh()}})
    androidx.activity.compose.BackHandler(enabled=inbox){inbox=false;stopQueue()}
    val beginNow by rememberUpdatedState<(Boolean)->Boolean>({begin(it)})
    val stopNow by rememberUpdatedState<(Boolean)->Unit>({stopCapture(it)})
    val cancelNow by rememberUpdatedState<()->Unit>({cancel()})
    val tapNow by rememberUpdatedState<()->Unit>({
        when(TalkTap.onTap(playing=playingId!=null,paused=paused,hasUnread=unread!=null)){
            TalkTap.Action.START_UNREAD->playQueue(TalkQueue.unread(notes))
            TalkTap.Action.PAUSE,TalkTap.Action.RESUME->togglePause()
            TalkTap.Action.NOTHING->{}
        }
    })
    val skipNow by rememberUpdatedState<(Int)->Unit>({skipBy(it)})
    val playingNow by rememberUpdatedState<()->Boolean>({playingId!=null})
    val gesture=Modifier.pointerInput(Unit){awaitEachGesture{
        val down=awaitFirstDown(requireUnconsumed=false)
        // a short tap is never a recording: wait out the hold time before the microphone opens
        var result=0
        var last=down
        withTimeoutOrNull(TalkTap.HOLD_MS){
            while(true){
                val c=awaitPointerEvent().changes.firstOrNull{it.id==down.id}
                if(c==null||c.isConsumed){result=2;break}
                last=c;val d=c.position-down.position
                if(c.changedToUp()){result=1;break}
                if(playingNow()){val k=TalkQueue.skip(d.x,d.y,swipePx);if(k!=0){c.consume();skipNow(k);result=3;break}}
            }
        }
        if(result==1){
            val d=last.position-down.position
            if(InboxSwipe.opens(d.x,d.y,last.uptimeMillis-down.uptimeMillis,swipePx))openNow() else tapNow()
            return@awaitEachGesture
        }
        if(result!=0){
            if(result==3)while(true){val c=awaitPointerEvent().changes.firstOrNull{it.id==down.id};if(c==null||c.changedToUp())break;c.consume()}
            return@awaitEachGesture
        }
        val gone=last.position-down.position
        if(!TalkTap.talks(gone.x,gone.y,viewConfiguration.touchSlop*com.bunnyos.friends.HoldGesture.SLOP_FACTOR)){
            while(true){
                val c=awaitPointerEvent().changes.firstOrNull{it.id==down.id}
                if(c==null||c.isConsumed)break
                val d=c.position-down.position
                if(InboxSwipe.opens(d.x,d.y,c.uptimeMillis-down.uptimeMillis,swipePx)){openNow();break}
                if(c.changedToUp())break
            }
            return@awaitEachGesture
        }
        // from here the finger is talking: wherever it slides, the page stays
        if(!beginNow(true))return@awaitEachGesture
        var away=false;var released=false
        try{
            while(true){
                val change=awaitPointerEvent().changes.firstOrNull{it.id==down.id}?:break
                if(change.changedToUp()){released=true;break}
                val far=(change.position-down.position).getDistance()>awayPx
                if(far!=away){away=far;slideAway=far}
                change.consume()
            }
        }catch(e:CancellationException){cancelNow();throw e}
        if(released&&!away)stopNow(true)else{cancelNow();if(released)status="Cancelled"}
    }}
    fun pair(){
        if(busy||challenge!=null)return
        busy=true;status=""
        scope.launch{try{challenge=withContext(Dispatchers.IO){TalkApi.challenge()}}
        catch(e:TalkHttp){status=if(e.status==429)"Try again in a few minutes" else "Could not get a code"}
        catch(_:Exception){status="Offline"}finally{busy=false}}
    }
    // BunnyTalk refused the old pairing: go straight to a fresh code, once each time the page comes up
    LaunchedEffect(available,identity?.id){if(available&&identity==null&&TalkApi.configured()&&withContext(Dispatchers.IO){store.needsRepair()})pair()}
    // the top light: blue while the watch is on the network (and paired), dark when notes would have to wait
    val online by produceState(TalkNet.connected(context)){
        val cm=context.getSystemService(android.net.ConnectivityManager::class.java)
        val cb=object:android.net.ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:android.net.Network){value=true}
            override fun onLost(network:android.net.Network){value=TalkNet.connected(context)}
        }
        runCatching{cm.registerDefaultNetworkCallback(cb)}
        awaitDispose{runCatching{cm.unregisterNetworkCallback(cb)}}
    }
    val sentAgo=if(sentId!=null)((SystemClock.elapsedRealtime()-sentAt)/1000f).coerceAtLeast(0f) else -1f
    val problem=listOf("Offline","Could not","unavailable","not allowed","Unable","Ask a parent","Too many","Try again","not sent").any{status.contains(it)}
    val live=TalkUi(
        mode=when{!TalkApi.configured()->TalkMode.SETUP_NEEDED;challenge!=null->TalkMode.CODE;identity==null->TalkMode.PAIR;inbox->TalkMode.INBOX;else->TalkMode.HOME},
        recording=recording,away=slideAway,levels=levels,elapsed=elapsed.toFloat(),sentAgo=sentAgo,pending=pending,failed=failed,waiting=(pending-failed).coerceAtLeast(0),
        unread=unread,unreadCount=unreadCount,hasNotes=notes.isNotEmpty(),envelopes=envs.toMap(),wave=playingId?.let{envs[it]?:TalkEnvelope.fallback(it)}?:emptyList(),playing=playingId!=null&&!paused,progress=if(playingId!=null)progress else -1f,playingId=playingId,code=challenge?.code?:"",codeLeft=challenge?.let{(leftSec*1000f/it.ttlMs).coerceIn(0f,1f)}?:1f,
        status=status,notes=notes,deleteNote=deleteNote,busy=busy,error=problem,online=online&&!status.startsWith("Offline"))
    val actions=TalkActions(
        playUnread={playQueue(TalkQueue.unread(notes))},openInbox={inbox=true;refresh()},closeInbox={inbox=false;stopQueue()},
        discardFailed={store.ids().filter(store::failed).forEach(store::remove);pending=store.ids().size;failed=0;status="Discarded"},
        pair=::pair,
        cancelPair={challenge=null;status=""},
        playNote=::playFrom,askDelete={deleteNote=it.id},
        openUnread={inbox=true;refresh();playQueue(TalkQueue.unread(notes))},
        confirmDelete={note->val who=identity;if(who!=null){busy=true;deleteNote=null;scope.launch{try{withContext(Dispatchers.IO){TalkApi.request("messages/"+note.id,who.token,"DELETE")};notes=notes.filterNot{it.id==note.id};status="Deleted"}catch(_:Exception){status="Unable to delete offline"}finally{busy=false;refresh()}}}},
    )
    Box(Modifier.fillMaxSize()){
        TalkStage(demo?.let{demoUi(it,t)}?:live,actions,t,gesture)
        if(!started)TalkSplash(running=ctx.active){started=true}
    }
}

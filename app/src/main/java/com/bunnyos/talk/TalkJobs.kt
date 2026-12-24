package com.bunnyos.talk

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.*
import com.bunnyos.BuildConfig
import com.bunnyos.MainActivity
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.TimeUnit

internal object TalkSignals {
    val revision=MutableStateFlow(0L)
    val focused=MutableStateFlow(false)
    fun changed(){revision.update{it+1}}
}
internal object TalkJobs {
    const val TAG="bunnytalk-send"
    private val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private const val OUTBOX="bunnytalk-outbox"
    private val kicks=java.util.concurrent.Executors.newSingleThreadExecutor()
    /**
     * Sends what is in the outbox as soon as there is a connection. A sender waiting out a back-off is started afresh,
     * so a connection that comes back is used at once; one that is sending gets another round after it, for a note
     * saved while it was finishing.
     */
    fun send(context:Context){
        val app=context.applicationContext
        kicks.execute{runCatching{
            val store=TalkStore(app);if(store.identity()==null||store.waiting().isEmpty())return@runCatching
            val manager=WorkManager.getInstance(app)
            val running=manager.getWorkInfosForUniqueWork(OUTBOX).get().any{it.state==WorkInfo.State.RUNNING}
            val request=OneTimeWorkRequestBuilder<TalkSendWorker>().setConstraints(network)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).addTag(TAG).build()
            manager.enqueueUniqueWork(OUTBOX,if(running)ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,request)
        }}
    }
    /** A connection that comes back sends the outbox at once, while the app is running; WorkManager covers the rest. */
    fun onConnection(context:Context){
        val app=context.applicationContext
        runCatching{app.getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(object:android.net.ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:android.net.Network){send(app)}
        })}
    }
    fun push(context:Context){
        if(TalkStore(context).identity()==null)return
        val request=OneTimeWorkRequestBuilder<TalkPushWorker>().setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("bunnytalk-register-push",ExistingWorkPolicy.KEEP,request)
    }
    /** Fetches the inbox in the background so the home sign knows about a new message even when the Talk page was never opened. */
    fun inbox(context:Context){
        val request=OneTimeWorkRequestBuilder<TalkInboxWorker>().setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("bunnytalk-inbox",ExistingWorkPolicy.REPLACE,request)
    }
    fun receipt(context:Context,id:String,state:String,device:String) {
        val request=OneTimeWorkRequestBuilder<TalkReceiptWorker>().setInputData(workDataOf("id" to id,"state" to state,"device" to device))
            .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("bunnytalk-receipt-$device-$id-$state",ExistingWorkPolicy.KEEP,request)
    }
}
/** Sends the outbox, oldest note first; see [TalkOutbox]. */
class TalkSendWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        val store=TalkStore(applicationContext)
        val identity=store.identity()?:return Result.failure()
        val box=object:TalkOutbox.Box{
            override fun waiting()=store.waiting()
            override fun gone(id:String){store.remove(id);TalkSignals.changed()}
            override fun refused(id:String){store.markFailed(id);TalkSignals.changed()}
            override fun answered(id:String)=store.answered(id)
        }
        // one sender at a time, so notes leave in the order they were recorded
        val drained=synchronized(sendLock){TalkOutbox.drain(box){id->sendOne(store,identity,id)}}
        return when(drained){TalkOutbox.Drain.DONE->Result.success();TalkOutbox.Drain.LATER->Result.retry();TalkOutbox.Drain.STOP->Result.failure()}
    }
    private fun sendOne(store:TalkStore,identity:TalkIdentity,id:String):TalkOutbox.Sent{
        val note=runCatching{store.pending(id)}.getOrNull()?:return TalkOutbox.Sent.REFUSED
        if(note.device!=identity.id)return TalkOutbox.Sent.GONE
        return try{
            val sent=TalkApi.request("messages",identity.token,"POST",note.bytes,"audio/mp4",mapOf("X-Client-Id" to id,"X-Recipients" to note.recipients))
            // kept under the server's id, so the child can listen again at once and without a connection
            runCatching{store.saveAudio(JSONObject(String(sent,Charsets.UTF_8)).getString("id"),note.bytes)}
            TalkOutbox.Sent.GONE
        }catch(e:TalkHttp){
            when(e.status){
                401->{if(store.forget(identity.id))TalkSignals.changed();TalkOutbox.Sent.STOP}
                // the server took this note on an earlier try, and it has since been deleted or has run out
                410->TalkOutbox.Sent.GONE
                400,403,409,413,415,422->TalkOutbox.Sent.REFUSED
                429->TalkOutbox.Sent.LATER
                else->TalkOutbox.Sent.ANSWERED
            }
        }catch(_:Exception){TalkOutbox.Sent.LATER}
    }
}
private val sendLock=Any()
class TalkInboxWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        val store=TalkStore(applicationContext);val identity=store.identity()?:return Result.failure()
        if(runAttemptCount>=6)return Result.failure()
        return try{
            val value=String(TalkApi.request("messages",identity.token),Charsets.UTF_8)
            store.snapshot(value,identity.id);TalkUnread.ensureLoaded(store);TalkUnread.snapshot(store,value);TalkSignals.changed();Result.success()
        }catch(e:TalkHttp){if(e.status in listOf(400,401,403))Result.failure()else Result.retry()}
        catch(_:Exception){Result.retry()}
    }
}
class TalkReceiptWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        val id=inputData.getString("id")?:return Result.failure();val state=inputData.getString("state")?:return Result.failure()
        val identity=TalkStore(applicationContext).identity()?:return Result.failure()
        if(identity.id!=inputData.getString("device")||runAttemptCount>=10)return Result.failure()
        return try{TalkApi.request("messages/$id/receipt",identity.token,"PUT",JSONObject().put("state",state).toString().toByteArray());Result.success()}
        catch(e:TalkHttp){if(e.status in listOf(400,401,403,404,410))Result.failure()else Result.retry()}
        catch(_:Exception){Result.retry()}
    }
}
internal object TalkFirebase {
    @Synchronized fun start(context:Context):Boolean = runCatching {
        if(!TalkApi.configured()||BuildConfig.BUNNY_FCM_APP_ID.isBlank()||BuildConfig.BUNNY_FCM_API_KEY.isBlank()||BuildConfig.BUNNY_FCM_PROJECT.isBlank()||BuildConfig.BUNNY_FCM_SENDER.isBlank())return@runCatching false
        if(FirebaseApp.getApps(context).isEmpty())FirebaseApp.initializeApp(context,FirebaseOptions.Builder()
            .setApplicationId(BuildConfig.BUNNY_FCM_APP_ID).setApiKey(BuildConfig.BUNNY_FCM_API_KEY)
            .setProjectId(BuildConfig.BUNNY_FCM_PROJECT).setGcmSenderId(BuildConfig.BUNNY_FCM_SENDER).build())
        FirebaseMessaging.getInstance().isAutoInitEnabled=true
        true
    }.getOrDefault(false)
}
class TalkPushWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        val identity=TalkStore(applicationContext).identity()?:return Result.failure()
        if(runAttemptCount>=8)return Result.failure()
        return try{
            val manager=applicationContext.getSystemService(NotificationManager::class.java)
            if(!manager.areNotificationsEnabled()||(Build.VERSION.SDK_INT>=33&&applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)||!TalkFirebase.start(applicationContext)){
                TalkApi.request("devices/me/push",identity.token,"DELETE");return Result.success()
            }
            val token=Tasks.await(FirebaseMessaging.getInstance().token,20,TimeUnit.SECONDS)
            TalkApi.request("devices/me/push",identity.token,"PUT",JSONObject().put("token",token).toString().toByteArray())
            Result.success()
        }catch(e:TalkHttp){if(e.status in listOf(400,401,403))Result.failure()else Result.retry()}
        catch(_:Exception){Result.retry()}
    }
}
class TalkApplication:Application(){
    override fun onCreate(){
        super.onCreate()
        com.bunnyos.Accent.load(this)
        com.bunnyos.game.GamesCurfew.load(this)
        TalkApi.battery={com.bunnyos.find.FindBattery.header(this)}
        // Raw recording/playing scratch files never survive a process restart.
        cacheDir.listFiles()?.filter{it.name.startsWith("bunnytalk-raw-")||it.name.startsWith("bunnytalk-play-")}?.forEach{it.delete()}
        if(TalkApi.configured()&&TalkStore(this).identity()!=null){TalkUnread.ensureLoaded(TalkStore(this));TalkJobs.inbox(this);TalkJobs.send(this);TalkJobs.onConnection(this);TalkJobs.push(this);com.bunnyos.music.SongSync.schedule(this);com.bunnyos.track.TrackWorld.wake(this);Thread{com.bunnyos.voice.VoiceSettings.sync(applicationContext)}.start()}
    }
}
class TalkPushService:FirebaseMessagingService(){
    override fun onNewToken(token:String){TalkJobs.push(applicationContext)}
    override fun onMessageReceived(message:RemoteMessage){
        if(TalkStore(this).identity()==null)return
        com.bunnyos.find.FindLogic.parsePush(message.data)?.let{com.bunnyos.find.FindRingService.onPush(applicationContext,it);return}
        // A parent changed the songs: carries only the library version, and "now" for Send now.
        if(message.data["musicVersion"]?.let{Regex("^[0-9]{1,12}$").matches(it)}==true){com.bunnyos.music.SongSync.onPush(applicationContext,message.data["musicNow"]=="1");return}
        if(message.data["gamesChanged"]=="1"){com.bunnyos.game.GamesCurfew.sync(applicationContext);return}
        // A parent switched location tracking on or off, or changed how closely: the watch asks.
        if(message.data["trackChanged"]=="1"){com.bunnyos.track.TrackWorld.sync(applicationContext);return}
        // A parent changed the special days or the birthday: the note says only that, and the watch asks.
        if(message.data["occasionsChanged"]=="1"){com.bunnyos.occasions.OccasionWorld.sync(applicationContext);return}
        val id=message.data["messageId"]?:return
        if(!Regex("^[a-f0-9-]{36}$").matches(id))return
        TalkUnread.ensureLoaded(TalkStore(this));TalkUnread.tracker.arrived(id)
        TalkSignals.changed();TalkJobs.inbox(applicationContext)
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        TalkAlert.post(this,id,java.time.LocalTime.now().hour)
    }
}

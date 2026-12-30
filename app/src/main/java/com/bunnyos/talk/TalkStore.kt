package com.bunnyos.talk

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.bunnyos.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.HttpURLConnection
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class TalkIdentity(val id: String, val token: String)
/** Every watch voice note goes to both parents. */
internal const val TALK_RECIPIENTS = "parent-a,parent-b"

internal data class PendingTalk(val id: String,val device: String,val recipients: String,val created: Long,val bytes: ByteArray)

internal class TalkStore(context: Context) {
    private val dir = File(context.noBackupFilesDir,"bunnytalk").apply { mkdirs() }
    private val outbox = File(dir,"outbox").apply { mkdirs() }
    companion object { private val lock = Any(); private const val KEY = "bunnytalk-v1"; private const val REPAIR = "repair"; private val idPattern=Regex("^[a-f0-9-]{36}$") }
    private fun key(): SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    private fun write(file: File,data: ByteArray) = synchronized(lock) {
        val c=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()); updateAAD(file.name.toByteArray()) }
        val atomic=AtomicFile(file); val stream=atomic.startWrite()
        try { stream.write(c.iv);stream.write(c.doFinal(data));atomic.finishWrite(stream) }
        catch(e:Exception){atomic.failWrite(stream);throw e}
    }
    private fun read(file: File): ByteArray? = synchronized(lock) {
        if(!file.exists()&&!File(file.path+".bak").exists())return@synchronized null
        val b=AtomicFile(file).readFully();require(b.size>=28)
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)));updateAAD(file.name.toByteArray())
        }.doFinal(b.copyOfRange(12,b.size))
    }
    fun identity(): TalkIdentity? = runCatching {
        read(File(dir,"identity"))?.let { val j=JSONObject(String(it,Charsets.UTF_8));TalkIdentity(j.getString("id"),j.getString("token")) }
    }.getOrNull()
    /** Pairs the watch as [i]. Everything of an earlier pairing goes except unsent notes, which are re-attached to [i] and sent as its own. */
    fun setIdentity(i:TalkIdentity) = synchronized(lock) {
        val keep=ids().mapNotNull{id->runCatching{pending(id)}.getOrNull()?.let{id to it}}
        dropAllButOutbox();write(File(dir,"identity"),JSONObject().put("id",i.id).put("token",i.token).toString().toByteArray())
        keep.forEach{(id,n)->write(File(outbox,id),noteJson(id,i.id,n.recipients,n.created,n.bytes))}
    }
    fun clear() = synchronized(lock) { dir.listFiles()?.forEach { if(it==outbox)it.listFiles()?.forEach { f->f.delete() } else it.delete() }; Unit }
    /**
     * BunnyTalk refused this watch's credential: the pairing is gone. Forgets it and everything that came with it, but keeps the
     * unsent notes for the next pairing, and remembers that the watch needs pairing again. Only acts while [device] is still the pairing.
     */
    fun forget(device:String) = synchronized(lock) {
        if(identity()?.id!=device)return@synchronized false
        dropAllButOutbox();File(dir,REPAIR).writeText("1");true
    }
    /** True after [forget] until the watch is paired again. */
    fun needsRepair():Boolean = identity()==null&&File(dir,REPAIR).exists()
    private fun dropAllButOutbox(){dir.listFiles()?.forEach{if(it!=outbox)it.delete()}}
    private fun noteJson(id:String,device:String,recipients:String,created:Long,bytes:ByteArray)=
        JSONObject().put("id",id).put("device",device).put("recipients",recipients).put("created",created)
            .put("bytes",Base64.encodeToString(bytes,Base64.NO_WRAP)).toString().toByteArray()
    fun save(bytes:ByteArray,recipients:String):String = synchronized(lock) {
        val identity=identity()?:error("Pair watch first");require(bytes.isNotEmpty()&&bytes.size<=2*1024*1024)
        require(recipients in listOf("parent-a","parent-b","parent-a,parent-b"))
        val id=UUID.randomUUID().toString()
        write(File(outbox,id),noteJson(id,identity.id,recipients,System.currentTimeMillis(),bytes));id
    }
    fun pending(id:String): PendingTalk? {
        require(idPattern.matches(id))
        return read(File(outbox,id))?.let {
            val j=JSONObject(String(it,Charsets.UTF_8))
            PendingTalk(j.getString("id"),j.getString("device"),j.getString("recipients"),j.getLong("created"),Base64.decode(j.getString("bytes"),Base64.NO_WRAP))
        }
    }
    /** Unsent notes, the refused ones left out; a note that can no longer be read is marked refused. */
    fun waiting():List<Waiting> = ids().filterNot(::failed).mapNotNull{id->
        runCatching{pending(id)}.fold({it?.let{n->Waiting(id,n.created)}},{markFailed(id);null})
    }
    fun ids():List<String> = synchronized(lock) { outbox.listFiles()?.map { it.name.removeSuffix(".bak") }?.filter(idPattern::matches)?.distinct()?:emptyList() }
    fun failed(id:String):Boolean = File(outbox,id+".failed").exists()
    fun markFailed(id:String){require(idPattern.matches(id));File(outbox,id+".failed").writeText("failed")}
    /** Counts one more time the server answered this note with an error; kept on the watch so restarts do not reset it. */
    fun answered(id:String):Int = synchronized(lock) {
        require(idPattern.matches(id))
        val file=File(outbox,id+".answers");val n=(file.takeIf{it.exists()}?.readText()?.toIntOrNull()?:0)+1
        file.writeText(n.toString());n
    }
    fun remove(id:String) = synchronized(lock) { require(idPattern.matches(id));AtomicFile(File(outbox,id)).delete();File(outbox,id+".failed").delete();File(outbox,id+".answers").delete();Unit }
    private val notePattern = Regex("^[A-Za-z0-9_-]{1,64}$")
    /** Cached voice note audio, encrypted like everything else; wiped with [clear]. */
    fun audio(id:String):ByteArray? = runCatching { require(notePattern.matches(id)); read(File(dir,"audio-$id")) }.getOrNull()
    fun saveAudio(id:String,bytes:ByteArray) = synchronized(lock) {
        require(notePattern.matches(id)&&bytes.isNotEmpty()&&bytes.size<=2*1024*1024)
        if(identity()!=null)write(File(dir,"audio-$id"),bytes)
    }
    fun envelope(id:String):List<Float>? = runCatching { require(notePattern.matches(id)); read(File(dir,"env2-$id"))?.let(TalkEnvelope::decode) }.getOrNull()
    /** Extra playback gain in dB for this note; 0 until its envelope is measured. */
    fun gainDb(id:String):Float = runCatching { require(notePattern.matches(id)); read(File(dir,"env2-$id"))?.let(TalkEnvelope::decodeGain) }.getOrNull()?:0f
    fun saveEnvelope(id:String,env:List<Float>,gainDb:Float) = synchronized(lock) {
        require(notePattern.matches(id)); if(identity()!=null)write(File(dir,"env2-$id"),TalkEnvelope.encode(env,gainDb))
    }
    fun trimAudio(keep:Set<String>) = synchronized(lock) {
        dir.listFiles()?.filter{it.isFile&&(it.name.startsWith("audio-")||it.name.startsWith("env"))}?.forEach{
            val id=it.name.substringAfter('-').substringBefore('.')
            if(it.name.startsWith("env-")||id !in keep)it.delete() // env- files are the old format without a gain byte
        }; Unit
    }
    /** Friend voice switch and gateway token, owned by com.bunnyos.voice.VoiceSettings. Wiped with [clear]. */
    fun voice():String? = runCatching { read(File(dir,"voice"))?.let {String(it,Charsets.UTF_8)} }.getOrNull()
    fun setVoice(value:String,device:String) = synchronized(lock) {
        if(identity()?.id==device)write(File(dir,"voice"),value.toByteArray())
    }
    /** Special-day switch and the child's birthday, owned by com.bunnyos.occasions.OccasionSettings. Wiped with [clear]. */
    fun occasions():String? = runCatching { read(File(dir,"occasions"))?.let {String(it,Charsets.UTF_8)} }.getOrNull()
    fun setOccasions(value:String,device:String) = synchronized(lock) {
        if(identity()?.id==device)write(File(dir,"occasions"),value.toByteArray())
    }
    /** Location tracking, owned by com.bunnyos.track: the parent's switch, and the positions not sent yet. Wiped with the pairing. */
    fun track():String? = runCatching { read(File(dir,"track"))?.let {String(it,Charsets.UTF_8)} }.getOrNull()
    fun setTrack(value:String,device:String) = synchronized(lock) {
        if(identity()?.id==device)write(File(dir,"track"),value.toByteArray())
    }
    fun trackQueue():ByteArray? = runCatching { read(File(dir,"track-queue")) }.getOrNull()
    fun setTrackQueue(value:ByteArray?,device:String) = synchronized(lock) {
        val f=File(dir,"track-queue");if(value==null)AtomicFile(f).delete() else if(identity()?.id==device)write(f,value)
    }
    private val phrasePattern = Regex("^[0-9a-f]{16,64}$")
    /** A spoken line kept for instant replay, or null when missing or older than [maxAgeMs]. Encrypted, and wiped with [clear]. */
    fun phrase(key:String,maxAgeMs:Long):ByteArray? = runCatching {
        require(phrasePattern.matches(key));val f=File(dir,"phrase-$key")
        if(System.currentTimeMillis()-f.lastModified()>maxAgeMs)null else read(f)
    }.getOrNull()
    fun savePhrase(key:String,bytes:ByteArray) = synchronized(lock) {
        require(phrasePattern.matches(key)&&bytes.isNotEmpty()&&bytes.size<=2*1024*1024)
        if(identity()!=null)write(File(dir,"phrase-$key"),bytes)
    }
    /** Drops lines whose key is not in [keep], and every greet- file: the old spoken greetings, which held the child's name. */
    fun trimPhrases(keep:Set<String>) = synchronized(lock) {
        dir.listFiles()?.filter{it.isFile&&(it.name.startsWith("greet-")||it.name.startsWith("phrase-")&&it.name.removePrefix("phrase-").substringBefore('.') !in keep)}?.forEach{it.delete()}; Unit
    }
    fun snapshot():String? = runCatching { read(File(dir,"inbox"))?.let {String(it,Charsets.UTF_8)} }.getOrNull()
    fun snapshot(value:String,device:String) = synchronized(lock) {
        if(identity()?.id==device)write(File(dir,"inbox"),value.toByteArray())
    }
    /** Ids of parent notes already listened to on this watch, so the home sign stays gone even before a snapshot says so. */
    fun heard():Set<String> = runCatching { read(File(dir,"heard"))?.let{String(it,Charsets.UTF_8).split(",").filter(idPattern::matches).toSet()} }.getOrNull()?:emptySet()
    fun saveHeard(ids:Set<String>) = synchronized(lock) { if(identity()!=null)write(File(dir,"heard"),ids.filter(idPattern::matches).takeLast(200).joinToString(",").toByteArray()) }
    /** Ids of parent notes the watch has already put up front, so each one is announced once, across restarts. */
    fun noticed():Set<String> = runCatching { read(File(dir,"noticed"))?.let{String(it,Charsets.UTF_8).split(",").filter(idPattern::matches).toSet()} }.getOrNull()?:emptySet()
    fun saveNoticed(ids:Set<String>) = synchronized(lock) { if(identity()!=null)write(File(dir,"noticed"),ids.filter(idPattern::matches).takeLast(200).joinToString(",").toByteArray()) }
}

internal class TalkHttp(val status:Int):Exception("HTTP $status")
internal object TalkApi {
    /** The watch's battery, sent on every request so parents see it under Find the watch; set by the application. */
    @Volatile var battery: (() -> String?)? = null
    fun configured():Boolean = runCatching {
        val u=URL(BuildConfig.BUNNYTALK_ORIGIN);u.protocol=="https"&&u.host.isNotBlank()&&u.userInfo==null&&u.path.isEmpty()&&u.query==null&&u.ref==null
    }.getOrDefault(false)
    fun request(path:String,token:String?=null,method:String="GET",data:ByteArray?=null,type:String="application/json",headers:Map<String,String> = emptyMap()):ByteArray {
        check(configured()){"Family server not configured"}
        val c=URL(BuildConfig.BUNNYTALK_ORIGIN+"/api/v1/"+path).openConnection() as HttpURLConnection
        try {
            c.requestMethod=method;c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=45000;c.useCaches=false
            if(token!=null){c.setRequestProperty("Authorization","Bearer $token");runCatching{battery?.invoke()}.getOrNull()?.let{c.setRequestProperty("X-Bunny-Battery",it)}}
            headers.forEach{(k,v)->c.setRequestProperty(k,v)}
            if(data!=null){c.doOutput=true;c.setRequestProperty("Content-Type",type);c.setFixedLengthStreamingMode(data.size);c.outputStream.use{it.write(data)}}
            val status=c.responseCode;if(status !in 200..299)throw TalkHttp(status)
            return c.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream();val b=ByteArray(8192)
                while(true){val n=input.read(b);if(n<0)break;if(out.size()+n>2*1024*1024)error("Response too large");out.write(b,0,n)}
                out.toByteArray()
            }
        }finally{c.disconnect()}
    }
    /** Streams a large response (a song) from [offset]; [read] learns whether the server resumed (206) or sent it whole (200). */
    fun download(path:String,token:String,offset:Long,read:(resumed:Boolean,input:java.io.InputStream)->Unit) {
        check(configured()){"Family server not configured"}
        val c=URL(BuildConfig.BUNNYTALK_ORIGIN+"/api/v1/"+path).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=45000;c.useCaches=false
            c.setRequestProperty("Authorization","Bearer $token");c.setRequestProperty("Accept-Encoding","identity")
            runCatching{battery?.invoke()}.getOrNull()?.let{c.setRequestProperty("X-Bunny-Battery",it)}
            if(offset>0)c.setRequestProperty("Range","bytes=$offset-")
            val status=c.responseCode
            if(status!=200&&status!=206)throw TalkHttp(status)
            c.inputStream.use{read(status==206&&offset>0,it)}
        }finally{c.disconnect()}
    }
    fun challenge():TalkChallenge = parseChallenge(String(request("pair/challenge",method="POST",data=ByteArray(0)),Charsets.UTF_8))
    fun poll(c:TalkChallenge):TalkPoll = parsePoll(String(request("pair/poll",method="POST",data=JSONObject().put("id",c.id).put("secret",c.secret).toString().toByteArray()),Charsets.UTF_8))
}
internal data class TalkChallenge(val id:String,val code:String,val secret:String,val ttlMs:Long)
internal sealed interface TalkPoll {
    data class Waiting(val ttlMs:Long):TalkPoll
    data class Paired(val identity:TalkIdentity):TalkPoll
    data object Locked:TalkPoll
}
internal fun parseChallenge(raw:String):TalkChallenge {
    val j=JSONObject(raw);val code=j.getString("code");require(Regex("^[0-9]{6}$").matches(code))
    return TalkChallenge(j.getString("id"),code,j.getString("secret"),j.getLong("ttlMs"))
}
internal fun parsePoll(raw:String):TalkPoll {
    val j=JSONObject(raw)
    return when(j.getString("status")){
        "paired"->{check(j.getString("member")=="child");TalkPoll.Paired(TalkIdentity(j.getString("id"),j.getString("token")))}
        "locked"->TalkPoll.Locked
        else->TalkPoll.Waiting(j.optLong("ttlMs",0))
    }
}

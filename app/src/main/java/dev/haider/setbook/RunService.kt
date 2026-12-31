package dev.haider.setbook

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.util.Locale

class RunCoordinator(private val app: KivoApp, private val coach: Coach) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: IntervalEngine? = null
    private var currentId: String? = null
    private var override: RunMovement? = null
    private var pausedStartedAt:Long?=null
    private var countdownJob:kotlinx.coroutines.Job?=null
    private var lastSavedAt = 0L
    private val mutableState = MutableStateFlow(EngineState(0, 0, 0, true, false))
    val state: StateFlow<EngineState> = mutableState
    private val mutableCountdown=MutableStateFlow<Int?>(null)
    val countdown: StateFlow<Int?> = mutableCountdown
    @Volatile var liveGps = false
        private set
    @Volatile var gpsOptedIn = false
        private set

    init {
        scope.launch {
            coach.loaded.await()
            val a = coach.book?.running?.active
            if (a?.status == RunStatus.ACTIVE) {
                persist(a.copy(status=RunStatus.PAUSED))
            }
        }
        scope.launch {
            while (true) {
                delay(250)
                val e = engine ?: continue
                val attempt = active() ?: continue
                val before = attempt.phaseIndex
                val completed = e.advance()
                if (completed.isNotEmpty()) {
                    val next = e.state()
                    val changed = recordTransitions(attempt,before,completed).copy(lastCheckpointAt=SystemClock.elapsedRealtime())
                    if (next.done) finish(changed,RunStatus.COMPLETED) else persist(changed)
                    if (!next.done) announceCurrent()
                } else if (SystemClock.elapsedRealtime()-lastSavedAt >= 10_000L) checkpoint(attempt)
                mutableState.value=e.state()
                RunService.refresh()
            }
        }
    }
    private fun active() = currentId?.let { id -> coach.book?.running?.attempts?.firstOrNull { it.id==id && it.status in setOf(RunStatus.ACTIVE,RunStatus.PAUSED) } }
    private fun recordTransitions(attempt:RunAttempt,firstIndex:Int,completed:List<RunPhase>):RunAttempt {
        if(completed.isEmpty()) return attempt
        val rows=attempt.phaseResults.toMutableList()
        completed.forEachIndexed { i,phase ->
            val order=firstIndex+i
            val planned=attempt.recipe.flattened().getOrNull(order)?.movement ?: phase.movement
            val recorded=rows.filter { it.order==order }.sumOf { it.activeMillis }
            val remaining=(phase.seconds*1000L-recorded).coerceAtLeast(0)
            rows+=PhaseResult(order,phase.round,planned,if(i==0) override ?: phase.movement else phase.movement,remaining)
        }
        override=null
        val state=engine?.state()
        return attempt.copy(phaseIndex=state?.phaseIndex ?: firstIndex+completed.size,phaseElapsedMillis=0,
            phaseMovementOverride=null,phaseResults=rows,activeMillis=state?.activeMillis ?: attempt.activeMillis)
    }
    private fun persist(attempt: RunAttempt) {
        val b = coach.book ?: return
        val old = b.running.attempts.indexOfFirst { it.id == attempt.id }
        val list = if (old < 0) listOf(attempt) + b.running.attempts else b.running.attempts.replace(old,attempt)
        var program = b.running.program
        if (attempt.scheduledId != null && program != null) {
            val index = program.schedule.indexOfFirst { it.id == attempt.scheduledId }
            if (index >= 0) program = program.copy(schedule=program.schedule.replace(index,program.schedule[index].copy(status=attempt.status)))
        }
        coach.change(b.copy(running=RunData(program,list)))
        lastSavedAt=SystemClock.elapsedRealtime()
    }
    fun start(context: Context, recipe: RunRecipe, scheduled: ScheduledRun? = null, indoor: Boolean = true, gps: Boolean = false): String {
        val existing = coach.book?.running?.active
        if (existing != null) return existing.id
        val attempt = RunAttempt(scheduledId=scheduled?.id,programId=if(scheduled!=null) coach.book?.running?.program?.id else null,
            dayNumber=scheduled?.dayNumber,repeatIndex=scheduled?.repeatIndex ?: 0,
            recipe=recipe,startedAt=System.currentTimeMillis(),localDate=LocalDate.now(),indoor=indoor)
        currentId=attempt.id
        override=null
        val count=coach.book?.running?.program?.preferences?.countdown==true
        engine=IntervalEngine(recipe,MonotonicClock { SystemClock.elapsedRealtime() },initiallyPaused=count)
        mutableState.value=engine!!.state()
        persist(if(count) attempt.copy(status=RunStatus.PAUSED) else attempt)
        gpsOptedIn=gps
        startService(context,attempt.id,gps)
        if(count) countdownJob=scope.launch {
            for(n in 3 downTo 1) { mutableCountdown.value=n;delay(1000) }
            if(currentId!=attempt.id) return@launch
            engine?.start();mutableCountdown.value=null;countdownJob=null
            active()?.let { persist(it.copy(status=RunStatus.ACTIVE,pausedAtElapsed=null)) }
            mutableState.value=engine?.state() ?: mutableState.value
        }
        return attempt.id
    }
    fun resume(context: Context, attempt: RunAttempt, gps: Boolean = false) {
        if (attempt.status !in setOf(RunStatus.PAUSED,RunStatus.ACTIVE)) return
        if(currentId==attempt.id && engine!=null) {
            countdownJob?.cancel();countdownJob=null;mutableCountdown.value=null
            pausedStartedAt?.let { val now=SystemClock.elapsedRealtime();if(now>=it) active()?.let { a->persist(a.copy(pausedMillis=a.pausedMillis+now-it,pausedAtElapsed=null)) } }
            pausedStartedAt=null
            engine?.start()
            if(engine?.state()?.paused==false) {
                active()?.let { persist(it.copy(status=RunStatus.ACTIVE,pausedAtElapsed=null)) }
                startService(context,attempt.id,gps)
            }
            mutableState.value=engine!!.state()
            return
        }
        val changed=attempt.copy(status=RunStatus.ACTIVE,pausedAtElapsed=null)
        currentId=attempt.id
        override=attempt.phaseMovementOverride
        engine=IntervalEngine(attempt.recipe,MonotonicClock { SystemClock.elapsedRealtime() },attempt.phaseIndex,attempt.phaseElapsedMillis,false,attempt.activeMillis)
        persist(changed)
        mutableState.value=engine!!.state()
        gpsOptedIn=gps
        startService(context,attempt.id,gps)
    }
    private fun startService(context: Context,id:String,gps:Boolean) {
        val intent=Intent(context,RunService::class.java).setAction(RunService.START).putExtra(RunService.ID,id).putExtra(RunService.GPS,gps)
        try { context.startForegroundService(intent) }
        catch (_: Exception) { pause(id) }
    }
    fun enableGps(context:Context,id:String) { gpsOptedIn=true;startService(context,id,true) }
    private fun checkpoint(a: RunAttempt) {
        val e=engine ?: return
        val state=e.state(); val (phase,elapsed)=e.checkpoint()
        persist(a.copy(phaseIndex=phase,phaseElapsedMillis=elapsed,phaseMovementOverride=override,activeMillis=state.activeMillis,
            status=if(state.paused) RunStatus.PAUSED else RunStatus.ACTIVE,lastCheckpointAt=SystemClock.elapsedRealtime()))
    }
    fun pause(id:String?=currentId) {
        if (id==null || id!=currentId) return
        val e=engine ?: return
        val wasPaused=e.state().paused
        e.pause(); mutableState.value=e.state()
        if(wasPaused) return
        pausedStartedAt=SystemClock.elapsedRealtime()
        active()?.let { val (phase,elapsed)=e.checkpoint();persist(it.copy(status=RunStatus.PAUSED,phaseIndex=phase,
            phaseElapsedMillis=elapsed,phaseMovementOverride=override,activeMillis=e.state().activeMillis,
            pausedAtElapsed=null,lastCheckpointAt=SystemClock.elapsedRealtime())) }
        RunService.releaseForPause()
    }
    fun saveAndExit(id: String) {
        if (id != currentId) return
        countdownJob?.cancel()
        countdownJob = null
        mutableCountdown.value = null
        pause(id)
        currentId = null
        engine = null
        pausedStartedAt = null
        stopTracking()
    }

    private fun stopTracking() {
        val service = Intent(app, RunService::class.java)
        app.stopService(service)
    }
    fun walkInstead(id:String?=currentId) {
        if(id!=currentId) return
        val e=engine ?: return
        if(e.state().paused || e.state().done) return
        var a=active() ?: return
        val before=e.state().phaseIndex
        val caught=e.advance()
        if(caught.isNotEmpty()) {
            a=recordTransitions(a,before,caught)
            if(e.state().done) { finish(a,RunStatus.COMPLETED);return }
        }
        val current=e.current() ?: return
        val (phaseIndex,elapsed)=e.checkpoint()
        val existing=a.phaseResults.filter { it.order==phaseIndex }.sumOf { it.activeMillis }
        val planned=a.recipe.flattened().getOrNull(phaseIndex)?.movement ?: current.movement
        if(current.movement!=RunMovement.WALK && (override ?: current.movement)!=RunMovement.WALK && elapsed>existing) {
            val split=PhaseResult(phaseIndex,current.round,planned,override ?: current.movement,elapsed-existing)
            a=a.copy(phaseResults=a.phaseResults+split)
        }
        if(e.switchToWalk()==null) return
        override=RunMovement.WALK
        active()?.let { val (index,phaseElapsed)=e.checkpoint();persist(it.copy(phaseIndex=index,phaseElapsedMillis=phaseElapsed,
            phaseMovementOverride=RunMovement.WALK,phaseResults=a.phaseResults,activeMillis=e.state().activeMillis,lastCheckpointAt=SystemClock.elapsedRealtime())) }
        mutableState.value=e.state(); announce("Walk instead · ${clock(e.state().remainingMillis/1000)} remaining")
    }
    fun skip(id:String?=currentId) {
        if(id!=currentId) return
        val e=engine ?: return
        var a=active() ?: return
        val before=e.state().phaseIndex
        val caught=e.advance()
        if(caught.isNotEmpty()) {
            a=recordTransitions(a,before,caught)
            if(e.state().done) { finish(a,RunStatus.COMPLETED);return }
        }
        val phase=e.current() ?: return
        val (_,elapsed)=e.checkpoint()
        val planned=a.recipe.flattened().getOrNull(e.state().phaseIndex)?.movement ?: phase.movement
        val already=a.phaseResults.filter { it.order==e.state().phaseIndex }.sumOf { it.activeMillis }
        val result=PhaseResult(e.state().phaseIndex,phase.round,planned,override ?: phase.movement,(elapsed-already).coerceAtLeast(0),skipped=true)
        val next=e.skip(); val state=e.state()
        override=null
        if(next==null) finish(a.copy(phaseIndex=state.phaseIndex,phaseResults=a.phaseResults+result,activeMillis=state.activeMillis),RunStatus.PARTIAL)
        else { persist(a.copy(phaseIndex=state.phaseIndex,phaseElapsedMillis=0,phaseMovementOverride=null,
            phaseResults=a.phaseResults+result,activeMillis=state.activeMillis,lastCheckpointAt=SystemClock.elapsedRealtime()));announceCurrent() }
        mutableState.value=state
    }
    fun finishEarly(id:String?=currentId) {
        if(id!=currentId) return
        val e=engine ?: return
        var a=active() ?: return
        val before=e.state().phaseIndex
        val caught=e.advance()
        if(caught.isNotEmpty()) {
            a=recordTransitions(a,before,caught)
            if(e.state().done) { finish(a,RunStatus.COMPLETED);return }
        }
        val phase=e.current()
        val (_,elapsed)=e.checkpoint()
        val planned=phase?.let { a.recipe.flattened().getOrNull(e.state().phaseIndex)?.movement ?: it.movement }
        val already=a.phaseResults.filter { it.order==e.state().phaseIndex }.sumOf { it.activeMillis }
        val rows=if(phase!=null && elapsed>already) a.phaseResults+PhaseResult(e.state().phaseIndex,phase.round,planned!!,override ?: phase.movement,elapsed-already) else a.phaseResults
        finish(a.copy(phaseIndex=e.state().phaseIndex,phaseResults=rows,activeMillis=e.state().activeMillis),RunStatus.PARTIAL)
    }
    private fun finish(a:RunAttempt,status:RunStatus) {
        countdownJob?.cancel();countdownJob=null;mutableCountdown.value=null
        val done=a.copy(status=status,endedAt=System.currentTimeMillis(),phaseElapsedMillis=0,phaseMovementOverride=null)
        val b=coach.book ?: return
        val program=b.running.program?.let { old ->
            var p=old
            if(a.scheduledId!=null) {
                val scheduledIndex=p.schedule.indexOfFirst { it.id==a.scheduledId }
                if(scheduledIndex>=0) p=p.copy(schedule=p.schedule.replace(scheduledIndex,p.schedule[scheduledIndex].copy(status=status)))
            }
            val baseline=if(p.baselineAttemptId==null && status==RunStatus.COMPLETED && a.dayNumber==1 && a.repeatIndex==0) a.id else p.baselineAttemptId
            p.copy(baselineAttemptId=baseline)
        }
        val list=if(b.running.attempts.any { it.id==a.id }) b.running.attempts.map { if(it.id==a.id) done else it } else listOf(done)+b.running.attempts
        coach.change(b.copy(running=RunData(program,list)))
        currentId=null;engine=null;mutableState.value=EngineState(done.phaseIndex,0,done.activeMillis,true,true)
        lastSavedAt=SystemClock.elapsedRealtime()
        gpsOptedIn=false
        stopTracking()
    }
    fun outcome(id:String,feeling:RunFeeling,notes:String,distanceMeters:Int?,source:DistanceSource?,inclinePercent:Double?) {
        val b=coach.book ?: return
        val i=b.running.attempts.indexOfFirst { it.id==id }
        if(i<0) return
        coach.change(b.copy(running=b.running.copy(attempts=b.running.attempts.replace(i,b.running.attempts[i].copy(
            feeling=feeling,notes=notes.take(500),distanceMeters=distanceMeters?.coerceAtLeast(0),distanceSource=source,
            inclinePercent=inclinePercent?.takeIf { it in 0.0..30.0 })))) )
    }
    fun addGpsDistance(meters:Int) {
        liveGps=true
        val a=active() ?: return
        persist(a.copy(distanceMeters=(a.distanceMeters ?: 0)+meters,distanceSource=DistanceSource.GPS))
    }
    fun gpsStopped() { liveGps=false }
    fun gpsStarted() { liveGps=true }
    fun currentAttempt(id:String) = coach.book?.running?.attempts?.firstOrNull { it.id==id }
    fun attach(context:Context,id:String) {
        val attempt=currentAttempt(id) ?: return
        if(currentId!=id || engine==null) {
            currentId=id;override=attempt.phaseMovementOverride
            engine=IntervalEngine(attempt.recipe,MonotonicClock { SystemClock.elapsedRealtime() },attempt.phaseIndex,
                attempt.phaseElapsedMillis,true,attempt.activeMillis)
            mutableState.value=engine!!.state()
            if(attempt.status==RunStatus.ACTIVE) persist(attempt.copy(status=RunStatus.PAUSED))
        }
    }
    fun discard(id:String) {
        val b=coach.book ?: return
        val attempt=b.running.attempts.firstOrNull { it.id==id } ?: return
        if(attempt.status !in setOf(RunStatus.ACTIVE,RunStatus.PAUSED)) return
        val program=b.running.program?.let { p ->
            val i=p.schedule.indexOfFirst { it.id==attempt.scheduledId }
            if(i>=0) p.copy(schedule=p.schedule.replace(i,p.schedule[i].copy(status=RunStatus.UPCOMING))) else p
        }
        coach.change(b.copy(running=RunData(program,b.running.attempts.filterNot { it.id==id })))
        if(currentId==id) { countdownJob?.cancel();countdownJob=null;mutableCountdown.value=null;currentId=null;engine=null;pausedStartedAt=null }
        stopTracking()
    }
    fun announceCurrent() {
        val phase=engine?.current() ?: return
        val movement=override ?: phase.movement
        announce("${movement.name.lowercase().replaceFirstChar(Char::uppercase)} for ${phase.seconds} seconds")
    }
    private fun announce(text:String) {
        val preferences=coach.book?.running?.program?.preferences
        if(preferences?.cues!=false) RunService.beep?.invoke()
        if(preferences?.vibration!=false) RunService.vibrate?.invoke()
        RunService.say(text)
    }
}

class RunService : Service() {
    companion object {
        const val START="dev.haider.setbook.run.START"
        const val PAUSE="dev.haider.setbook.run.PAUSE"
        const val RESUME="dev.haider.setbook.run.RESUME"
        const val STOP="dev.haider.setbook.run.STOP"
        const val EXIT="dev.haider.setbook.run.EXIT"
        const val ID="attempt"
        const val GPS="gps"
        @Volatile private var instance:RunService?=null
        @Volatile var speech:((String)->Unit)?=null
        @Volatile private var pendingSpeech:String?=null
        @Volatile var beep:(()->Unit)?=null
        @Volatile var vibrate:(()->Unit)?=null
        fun refresh() { instance?.refreshNotification() }
        fun releaseForPause() { instance?.let { it.stopGps();it.releaseLock();it.tts?.stop();it.releaseAudioFocus();it.refreshNotification() } }
        fun say(text:String) { val speak=speech;if(speak!=null) speak(text) else pendingSpeech=text }
        private fun flushSpeech() { val text=pendingSpeech ?: return;pendingSpeech=null;speech?.invoke(text) }
        fun clearSpeech() { pendingSpeech=null;speech=null;beep=null;vibrate=null }
    }
    private val app get()=application as KivoApp
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private var heldLock:PowerManager.WakeLock?=null
    private var tts:TextToSpeech?=null
    private var gpsListener:LocationListener?=null
    private var gpsPrevious:Location?=null
    private var gpsActive=false
    private var audio:AudioManager?=null
    private var focusRequest:AudioFocusRequest?=null
    private var attemptId=""
    private var notificationUpdatedAt=0L
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate() {
        super.onCreate()
        instance=this
        manager.createNotificationChannel(NotificationChannel("kivo_running","Running session",NotificationManager.IMPORTANCE_LOW).apply {
            description="Ongoing Kivo interval and running session controls"
        })
        initSpeech()
        beep={ runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION,45).apply { startTone(ToneGenerator.TONE_PROP_BEEP,90);release() } } }
        vibrate={ runCatching {
            val vibrator=getSystemService(Vibrator::class.java)
            vibrator.vibrate(VibrationEffect.createOneShot(55,VibrationEffect.DEFAULT_AMPLITUDE))
        } }
    }
    private fun initSpeech() {
        tts=TextToSpeech(this) { status ->
            val engine=tts
            if(status==TextToSpeech.SUCCESS && engine!=null) {
                val locale=Locale.getDefault()
                engine.language=locale
                val offline=engine.voices?.firstOrNull { it.locale.language==locale.language && !it.isNetworkConnectionRequired }
                if(offline!=null) engine.voice=offline
                speech={message ->
                    val prefs=app.coach.book?.running?.program?.preferences
                    if(prefs?.voice!=false && offline!=null && engine.voice?.isNetworkConnectionRequired==false) {
                        requestAudioFocus();engine.speak(message,TextToSpeech.QUEUE_FLUSH,null,"kivo-run-cue")
                    }
                }
                flushSpeech()
            }
        }
    }
    private fun requestAudioFocus() {
        val am=getSystemService(AudioManager::class.java);audio=am
        val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) tts?.stop()
            }.build()
        focusRequest = request
        am.requestAudioFocus(request)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val id=intent?.getStringExtra(ID) ?: attemptId
        if(id.isBlank()) { stopSelf(startId);return START_NOT_STICKY }
        val action=intent?.action
        val record=app.runs.currentAttempt(id)
        if(record==null || record.status !in setOf(RunStatus.ACTIVE,RunStatus.PAUSED)) {
            // A notification can outlive its attempt. Never let its old action attach to,
            // pause, or stop a newer foreground session.
            if(attemptId.isBlank() || attemptId==id) {
                stopResources()
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        if(attemptId.isNotBlank() && attemptId!=id) return START_NOT_STICKY
        attemptId=id
        val gps=intent?.getBooleanExtra(GPS,false) ?: app.runs.gpsOptedIn
        val notification=notification()
        val timerType = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val gpsType = if (gps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        startForeground(98, notification, timerType or gpsType)
        acquireLock()
        if(gps) startGps()
        if(action==PAUSE) { app.runs.pause(id);stopGps();releaseLock();refreshNotification() }
        if(action==RESUME) app.runs.resume(this,record,gps)
        if(action==STOP) { app.runs.finishEarly(id);stopResources();stopSelf() }
        if(action==EXIT) app.runs.saveAndExit(id)
        if(action==START) app.runs.announceCurrent()
        return START_NOT_STICKY
    }
    private fun acquireLock() {
        val pm=getSystemService(PowerManager::class.java)
        if(heldLock?.isHeld==true) return
        heldLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Kivo:RunningIntervals").apply { setReferenceCounted(false);acquire(2*60*60*1000L) }
    }
    private fun releaseLock() { heldLock?.takeIf { it.isHeld }?.release();heldLock=null }
    private fun releaseAudioFocus() {
        focusRequest?.let { audio?.abandonAudioFocusRequest(it) }
        focusRequest=null
    }
    private fun startGps() {
        if(gpsActive || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) return
        val location=getSystemService(LocationManager::class.java)
        val listener=LocationListener { current ->
            if(current.accuracy>50 || System.currentTimeMillis()-current.time>15_000) {gpsPrevious=null;return@LocationListener}
            val previous=gpsPrevious;gpsPrevious=current
            if(previous==null || previous.accuracy>50 || System.currentTimeMillis()-previous.time>15_000) return@LocationListener
            val meters=previous.distanceTo(current);val seconds=(current.time-previous.time)/1000f
            if(meters in 3f..500f && seconds>0 && meters/seconds<=12f) app.runs.addGpsDistance(meters.toInt())
        }
        gpsListener=listener
        try {
            location.requestLocationUpdates(LocationManager.GPS_PROVIDER,2000L,3f,listener,mainLooper)
            gpsPrevious=null;gpsActive=true;app.runs.gpsStarted()
        } catch (_: SecurityException) { gpsListener=null;app.runs.gpsStopped() }
        catch (_: IllegalArgumentException) { gpsListener=null;app.runs.gpsStopped() }
    }
    private fun stopGps() {
        gpsListener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }
        gpsListener=null;gpsPrevious=null;gpsActive=false;app.runs.gpsStopped()
    }
    private fun notification():Notification {
        val attempt=app.runs.currentAttempt(attemptId)
        val state=app.runs.state.value
        val phase=attempt?.recipe?.flattened()?.getOrNull(state.phaseIndex)
        val movement=attempt?.phaseMovementOverride ?: phase?.movement
        val label=movement?.name?.lowercase()?.replaceFirstChar(Char::uppercase) ?: "Running session"
        val paused=state.paused
        val open=PendingIntent.getActivity(this,99,Intent(this,MainActivity::class.java).putExtra("open","run").putExtra(ID,attemptId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val command=if(paused) RESUME else PAUSE
        val action=PendingIntent.getService(this,if(paused)100 else 101,Intent(this,RunService::class.java).setAction(command).putExtra(ID,attemptId)
            .putExtra(GPS,app.runs.gpsOptedIn),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, "kivo_running")
        val icon = if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val control = Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon),
            if (paused) "Resume" else "Pause", action).build()
        b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Kivo · $label")
            .setContentText("${clock(state.remainingMillis/1000)} remaining · ${if(paused) "Paused" else "Tap to return"}")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(control)
        return b.build()
    }
    private fun refreshNotification() {
        val now=SystemClock.elapsedRealtime()
        if(attemptId.isNotBlank() && now-notificationUpdatedAt>=1000L) { notificationUpdatedAt=now;manager.notify(98,notification()) }
    }
    override fun onTaskRemoved(rootIntent:Intent?) { super.onTaskRemoved(rootIntent) }
    private fun stopResources() {
        stopGps();releaseLock();RunService.clearSpeech()
        tts?.stop();tts?.shutdown();tts=null
        releaseAudioFocus()
    }
    override fun onDestroy() { if(instance===this) instance=null;stopResources();super.onDestroy() }
}

package dev.haider.setbook

import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import androidx.core.content.edit
import androidx.core.net.toUri
import android.widget.RemoteViews
import java.time.LocalDate
import kotlinx.coroutines.*

class KivoApp : Application() {
    internal val updates by lazy { KivoUpdates(this) }
    val coach by lazy { Coach(this) }
    val runs by lazy { RunCoordinator(this, coach) }
}

// All entry points share one writer, including when the activity is not running.
private fun BroadcastReceiver.useJournal(context:Context,work:suspend (Coach,Book)->Unit) {
    val pending=goAsync()
    val vm=(context.applicationContext as KivoApp).coach
    vm.scope.launch {
        try {
            withTimeoutOrNull(8500) {
                vm.loaded.await()
                vm.book?.let { work(vm,it) }
            }
        } finally {pending.finish()}
    }
}

private const val REST_DUE = "dev.haider.setbook.GYM_REST_DUE"

class GymRestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REST_DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED -> useJournal(context) { vm, book ->
                withContext(Dispatchers.IO) {
                    // Ignore a late delivery if another session or a lock change superseded it.
                    if (vm.book === book) Controls.refreshRest(context, book)
                }
            }
        }
    }
}

class WorkoutAction:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) = useJournal(context) { vm,book ->
        if (vm.busy) return@useJournal
        val next=book.remoteAction(intent.getStringExtra("token") ?: "",intent.action ?: "",System.currentTimeMillis())
        if(next!=book) vm.saveFromRemote(next)
    }
}
open class PlanWidget:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) = useJournal(context) { _,book ->
        withContext(Dispatchers.IO) { Controls.widgets(context,book) }
    }
}
class WeekWidget:PlanWidget()

object Controls {
    private const val NOTIFICATION=83
    private const val CHANNEL="sets"
    private fun open(c:Context,route:String) = PendingIntent.getActivity(c,route.hashCode(),
        Intent(c,MainActivity::class.java).putExtra("open",route).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun widgets(c:Context,b:Book) {
        val manager=AppWidgetManager.getInstance(c) ?: return
        val today=LocalDate.now()
        val active=b.active
        for(provider in listOf(PlanWidget::class.java,WeekWidget::class.java)) {
            val ids=manager.getAppWidgetIds(ComponentName(c,provider))
            if(ids.isEmpty()) continue
            val weekly=provider==WeekWidget::class.java
            val view=RemoteViews(c.packageName,R.layout.workout_widget)
            val title:String
            val subtitle:String
            val label:String
            when {
                b.prefs.locked -> {
                    label="Kivo"
                    title="Private journal"
                    subtitle="Unlock in the app"
                }
                weekly -> {
                    val sessions=b.history.filter {it.day>=today.monday() && it.day<=today}
                    label="This week · ${today.monday().label("d MMM")} onward"
                    title="${sessions.size} sessions"
                    subtitle="${sessions.sumOf {it.count}} sets · ${sessions.sumOf {it.minutes()}} min"
                }
                active!=null -> {
                    label="In progress · ${active.title}"
                    title=active.current.name
                    subtitle="${active.count} / ${active.total} sets · Resume"
                }
                else -> {
                    val plan=b.plan(today)
                    label=today.label()
                    title=plan.title
                    subtitle=when {
                        b.history.any {it.day==today}->"Training logged · Open Kivo"
                        plan.moves.isEmpty()->"No exercises scheduled"
                        else->"${plan.moves.size} exercises · ${plan.moves.sumOf {it.sets}} sets"
                    }
                }
            }
            view.setTextViewText(R.id.widget_label,label)
            view.setTextViewText(R.id.widget_title,title)
            view.setTextViewText(R.id.widget_subtitle,subtitle)
            view.setOnClickPendingIntent(R.id.widget_body,open(c,if(weekly)"history" else if(active!=null)"lift" else "today"))
            manager.updateAppWidget(ids,view)
        }
    }

    fun sync(c:Context,b:Book) {
        runCatching { widgets(c,b) }
        runCatching { notifyWorkout(c,b) }
    }

    private const val REST_CHANNEL = "gym_rest_ready"
    private const val WAITING = "waiting"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var wake: Runnable? = null

    // SystemUI runs the visible clocks. One callback changes the card when rest ends.
    // The alarm is a fallback for process death or sleep, without exact-alarm access.
    private fun schedule(c: Context, key: String?, until: Long = 0) {
        val prefs = c.getSharedPreferences("gym_card", Context.MODE_PRIVATE)
        wake?.let { main.removeCallbacks(it) }
        wake = null
        if (key == null && !prefs.contains(WAITING)) return
        val alarm = c.getSystemService(AlarmManager::class.java)
        val tick = PendingIntent.getBroadcast(c, NOTIFICATION,
            Intent(c, GymRestReceiver::class.java).setAction(REST_DUE), PendingIntent.FLAG_IMMUTABLE)
        prefs.edit { putString(WAITING, key) }
        if (key == null) {
            alarm.cancel(tick)
            return
        }
        wake = Runnable { runCatching { tick.send() } }.also {
            main.postDelayed(it, (until - System.currentTimeMillis()).coerceAtLeast(1))
        }
        runCatching { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, tick) }
    }

    @Synchronized
    fun refreshRest(c: Context, b: Book) {
        if (c.getSharedPreferences("gym_card", Context.MODE_PRIVATE).contains(WAITING)) {
            runCatching { notifyWorkout(c, b) }
        }
    }

    private fun cardView(c: Context, w: Workout, card: WorkoutCard, now: Long, expanded: Boolean): RemoteViews {
        val base = SystemClock.elapsedRealtime() + (if (card.resting) w.until else w.started) - now
        return RemoteViews(c.packageName, R.layout.gym_card).apply {
            setTextViewText(R.id.gym_title, card.title)
            setTextViewText(R.id.gym_detail, if (expanded) card.details else card.brief)
            setTextViewText(R.id.gym_clock_label, if (card.resting) "REST" else "ELAPSED")
            setChronometerCountDown(R.id.gym_clock, card.resting)
            setChronometer(R.id.gym_clock, base, null, true)
            setViewVisibility(R.id.gym_extra, if (expanded) View.VISIBLE else View.GONE)
            if (expanded) {
                setProgressBar(R.id.gym_progress, w.total, w.count, false)
                val next = card.following
                setViewVisibility(R.id.gym_preview, if (next == null) View.GONE else View.VISIBLE)
                if (next != null) {
                    setTextViewText(R.id.gym_next_label, if (card.firstAfterSwitch) "THEN" else "UP NEXT")
                    setTextViewText(R.id.gym_next_name, next.name)
                    setTextViewText(R.id.gym_next_target, "${next.label} · ${next.target}")
                    val thumbnail = exerciseMedia[next.name]?.let {
                        runCatching { loadThumbnail(c, it.illustration) }.getOrNull()
                    }
                    setViewVisibility(R.id.gym_thumbnail, if (thumbnail == null) View.GONE else View.VISIBLE)
                    setImageViewBitmap(R.id.gym_thumbnail, thumbnail)
                }
            }
        }
    }

    // Keep the notification dismissible and bridgeable so its actions still reach Wear OS.
    @Synchronized
    private fun notifyWorkout(c: Context, b: Book) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val now = System.currentTimeMillis()
        val w = b.active
        val card = b.workoutCard(now)
        if (w == null || card == null || !nm.areNotificationsEnabled() ||
            nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            nm.cancel(NOTIFICATION)
            schedule(c, null)
            return
        }
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Workout controls", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(REST_CHANNEL, "Gym rest complete", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alert when your next set is ready while the phone is locked"
            enableVibration(true)
        })
        val waiting = c.getSharedPreferences("gym_card", Context.MODE_PRIVATE).getString(WAITING, null)
        val alert = w.restJustEnded(waiting, now) &&
            (c.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                !c.getSystemService(PowerManager::class.java).isInteractive) &&
            nm.getNotificationChannel(REST_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        schedule(c, if (card.resting) w.restKey() else null, w.until)

        val progress = "${w.count}/${w.total} sets"
        val state = when {
            card.resting -> "Rest · $progress"
            alert -> "Rest complete · $progress"
            else -> progress
        }
        val caption = buildString {
            append(card.details)
            card.following?.let { append(" · Next: ${it.name}") }
            if (card.resting) append(" · Rest until " + android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(w.until)))
        }
        val builder = Notification.Builder(c, if (alert) REST_CHANNEL else CHANNEL)
            .setSmallIcon(R.drawable.ic_gym)
            .setContentTitle(card.title).setContentText(caption).setSubText(state)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(cardView(c, w, card, now, false))
            .setCustomHeadsUpContentView(cardView(c, w, card, now, false))
            .setCustomBigContentView(cardView(c, w, card, now, true))
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(!alert).setShowWhen(false)
            .setLocalOnly(false).setOngoing(false)
            .setContentIntent(open(c, "lift"))
        // Bound the countdown if Android delays delivery of the backup alarm.
        if (card.resting) builder.setTimeoutAfter(w.until - now + 1000)
        fun add(key: String, title: String) {
            val token = w.token()
            val i = Intent(c, WorkoutAction::class.java).setAction(key)
                .setData("setbook://session/$token".toUri()).putExtra("token", token)
            val pending = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, title, pending).build())
        }
        card.current?.let {
            add("log", "Log set ${it.row + 1}")
            if (card.resting) {
                add("extend", "+15 sec")
                add("skip", "End rest")
            } else if (card.following != null) add("next", "Next exercise")
        }
        nm.notify(NOTIFICATION, builder.build())
    }
}

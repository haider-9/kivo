package dev.haider.setbook

import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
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

    // Wear OS mirrors dismissible phone notifications and their action intents.
    // Ongoing and local-only notifications would never reach the paired watch.
    private fun notifyWorkout(c:Context,b:Book) {
        val nm=c.getSystemService(NotificationManager::class.java)
        val w=b.active
        if(w==null || !b.prefs.controls || b.prefs.locked || !nm.areNotificationsEnabled()) {
            nm.cancel(NOTIFICATION)
            return
        }
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Workout controls",NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null,null)
            enableVibration(false)
        })
        val next=w.openMove()?.let { w.moves[it] }
        val row=next?.lifts?.indexOfFirst { !it.done } ?: -1
        val lift=next?.lifts?.getOrNull(row)
        val rest=if(w.until>System.currentTimeMillis()) {
            val at=java.time.Instant.ofEpochMilli(w.until).atZone(java.time.ZoneId.systemDefault())
            " · Rest until "+at.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
        } else ""
        val caption=if(lift!=null) "Set ${row+1} · ${b.prefs.display(lift.kg)} ${b.prefs.unit} × ${lift.reps}$rest" else "Open Kivo to finish and save"
        val builder=Notification.Builder(c,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(next?.name ?: "All sets logged")
            .setContentText(caption)
            .setStyle(Notification.BigTextStyle().bigText(caption))
            .setSubText("${w.count}/${w.total} sets")
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true).setShowWhen(false)
            .setLocalOnly(false).setOngoing(false)
            .setContentIntent(open(c,"lift"))
        fun add(key:String,title:String) {
            val i=Intent(c,WorkoutAction::class.java).setAction(key)
                .setData(Uri.parse("setbook://session/${w.token()}")).putExtra("token",w.token())
            val pending=PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,title,pending).build())
        }
        if(lift!=null) {
            add("log","Log set ${row+1}")
            if(rest.isNotEmpty()) {
                add("extend","+15 sec")
                add("skip","End rest")
            } else if(w.moves.count { m -> m.lifts.any { !it.done } }>1) add("next","Next exercise")
        }
        nm.notify(NOTIFICATION,builder.build())
    }
}

package dev.haider.setbook

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class RunPlanReminder:BroadcastReceiver() {
    companion object {
        private const val ACTION="dev.haider.setbook.RUN_REMINDER"
        private const val REQUEST=47
        fun schedule(context:Context,program:RunProgram?) {
            val alarms=context.getSystemService(AlarmManager::class.java)
            val pending=PendingIntent.getBroadcast(context,REQUEST,Intent(context,RunPlanReminder::class.java).setAction(ACTION),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            alarms.cancel(pending)
            if(program?.preferences?.reminders!=true) return
            val next=program.schedule.filter { it.recipe!=null && !it.optional && it.status==RunStatus.UPCOMING && it.date>=LocalDate.now() }.minByOrNull { it.date } ?: return
            val zone=ZoneId.systemDefault()
            var at=next.date.atTime(LocalTime.of(9,0)).atZone(zone).toInstant().toEpochMilli()
            if(at<=System.currentTimeMillis()) at=LocalDate.now().plusDays(1).atTime(9,0).atZone(zone).toInstant().toEpochMilli()
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pending)
        }
    }
    override fun onReceive(context:Context,intent:Intent) {
        val app=context.applicationContext as KivoApp
        val pending=goAsync()
        app.coach.scope.launch {
            try {
                app.coach.loaded.await()
                val program=app.coach.book?.running?.program
                schedule(context,program)
                if(intent.action==ACTION && program?.preferences?.reminders==true) notify(context,program)
            } finally { pending.finish() }
        }
    }
    private fun notify(context:Context,program:RunProgram) {
        val next=program.schedule.filter { it.recipe!=null && !it.optional && it.status==RunStatus.UPCOMING && it.date>=LocalDate.now() }.minByOrNull { it.date } ?: return
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("kivo_run_reminder","Running plan reminders",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(context,48,Intent(context,MainActivity::class.java).putExtra("open","running-schedule")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder=Notification.Builder(context,"kivo_run_reminder")
        manager.notify(48,builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Kivo · Running plan")
            .setContentText("Day ${next.dayNumber} is planned for today").setContentIntent(open).setAutoCancel(true).build())
    }
}

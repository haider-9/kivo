package dev.haider.setbook

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*

import android.app.*
import android.content.*
import android.os.Build
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import java.util.Calendar
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.AlertDialog

@Suppress("DEPRECATION")
fun authenticate(activity:Activity,success:()->Unit) {
    if(!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
        android.widget.Toast.makeText(activity,"Set up a device PIN or biometrics first.",android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val prompt=BiometricPrompt.Builder(activity).setTitle("Unlock Kivo").setDeviceCredentialAllowed(true).build()
    prompt.authenticate(CancellationSignal(),activity.mainExecutor,object:BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult) {success()}
    })
}

class Reminder:BroadcastReceiver() {
    companion object {
        fun schedule(c:Context,minutes:Int) {
            val am=c.getSystemService(AlarmManager::class.java)
            val action=PendingIntent.getBroadcast(c,3,Intent(c,Reminder::class.java).setAction("dev.haider.setbook.DAILY"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            c.getSharedPreferences("clock",0).edit().putInt("minutes",minutes).apply()
            am.cancel(action)
            if(minutes<0)return
            val at=Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY,minutes/60);set(Calendar.MINUTE,minutes%60);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)
                if(timeInMillis<=System.currentTimeMillis())add(Calendar.DATE,1)
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at.timeInMillis,action)
        }
    }
    override fun onReceive(context:Context,intent:Intent) {
        val time=context.getSharedPreferences("clock",0).getInt("minutes",-1)
        if(time<0)return
        schedule(context,time)
        if(intent.action!="dev.haider.setbook.DAILY")return
        val nm=context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("daily","Daily reminder",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(context,4,Intent(context,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val note=Notification.Builder(context,"daily").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Kivo").setContentText("Your plan and daily check-in are ready.")
            .setContentIntent(open).setAutoCancel(true).build()
        if(nm.areNotificationsEnabled())nm.notify(7,note)
    }
}
@Composable fun Toggle(label:String,value:Boolean,onChange:(Boolean)->Unit) {
    Across {Text(label,Modifier.weight(1f),fontWeight=FontWeight.Medium);Switch(value,onChange)}
}
@Composable
fun WorkoutCardToggle(vm: Coach, prefs: Prefs) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.book?.prefs?.let { vm.prefs(it.copy(controls = true)) }
        else vm.message = "Allow Kivo notifications to show the workout card."
    }
    Toggle("Lock screen & Wear OS", prefs.controls) { enable ->
        when {
            enable && prefs.locked -> vm.message = "App lock hides workout details. Turn it off in Settings first."
            enable && Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else -> vm.prefs(prefs.copy(controls = enable))
        }
    }
    Hint(if (prefs.locked) "App lock hides workout details and disables external controls."
        else "Show your next exercise and rest alerts on the lock screen and paired watch. Anyone with access can log sets.")
}

@Composable fun ColumnScope.Settings(vm:Coach,b:Book,close:()->Unit) {
    val c=LocalContext.current
    val activity=LocalActivity.current
    val p=b.prefs
    var reset by remember {mutableStateOf(false)}
    var password by remember {mutableStateOf("")}
    var confirm by remember {mutableStateOf("")}
    var target by remember {mutableStateOf<Uri?>(null)}
    var restoring by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        restoring=false;target=it
    }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {restoring=true;target=it}
    val clear={password="";confirm="";target=null}
    target?.let { uri->
        AlertDialog(onDismissRequest=clear,title={Title(if(restoring)"Restore backup" else "Protect backup")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Hint(if(restoring)"Restoring replaces your workouts, photos and plans. The current device lock setting stays in place."
                    else "Include all workouts and photos. Choose at least 10 characters. A lost passphrase cannot be recovered.")
                Field(password,"Passphrase",kind=KeyboardType.Password){password=it}
                if(!restoring)Field(confirm,"Repeat passphrase",kind=KeyboardType.Password){confirm=it}
            }
        },confirmButton={TextButton({
            val pass=password
            val reading=restoring
            clear();vm.busy=true
            scope.launch {
                try {
                    val result=withContext(Dispatchers.IO) {
                        if(reading) requireNotNull(c.contentResolver.openInputStream(uri)).use { Backup.restore(c.pictures(),pass,it) }
                        else {
                            requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).use { Backup.export(b,c.pictures(),pass,it) }
                            null
                        }
                    }
                    if(result!=null)vm.change(result.copy(prefs=result.prefs.copy(locked=p.locked,reminder=p.reminder,controls=p.controls)))
                    vm.message=if(reading)"Backup restored" else "Encrypted backup saved"
                } catch(ex:Exception) {vm.message=if(reading)"Restore failed. Check file, passphrase and free space." else "Backup failed. Check file access and space."}
                finally {vm.busy=false}
            }
        },enabled=password.length>=10 && (restoring || password==confirm)) { Text(if(restoring)"Replace & restore" else "Export") }},
            dismissButton={TextButton(clear){Text("Cancel")}})
    }
    fun time() {
        val current=if(p.reminder<0)1080 else p.reminder
        TimePickerDialog(c,{_,h,m->vm.prefs(p.copy(reminder=h*60+m))},current/60,current%60,true).show()
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it)time() else vm.message="Allow notifications to enable reminders."
    }
    Top("Settings",close)
    if(reset) NumberDialog("Default rest in seconds",p.rest.toString(),0.0,900.0,close={reset=false}) {
        vm.prefs(p.copy(rest=it.toInt()))
    }
    Page {
        Gap();Title("Appearance");Gap()
        Choices(styleNames,p.style){vm.prefs(p.copy(style=it))}
        Gap(6)
        Panel {
            Toggle("Light mode",p.light){vm.prefs(p.copy(light=it))}
            Gap()
            if (p.style=="Material" || p.style=="Cookie") Across {
                accents.forEachIndexed {i,color->
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.size(48.dp).clip(if(p.style=="Cookie")Cookie(9) else CircleShape).background(color).clickable {vm.prefs(p.copy(accent=i))},contentAlignment=Alignment.Center) {
                            if(i==p.accent)Icon(Icons.Rounded.Check,"Selected",tint=Color.Black)
                        }
                        Hint(accentNames[i])
                    }
                }
            }
        }
        Gap(20);Title("Training");Gap()
        Panel {
            Toggle("Suggest progression",p.suggest){vm.prefs(p.copy(suggest=it))}
            WorkoutCardToggle(vm, p)
            Gap()
            Toggle("Use pounds",p.pounds, {vm.prefs(p.copy(pounds=it))})
            ItemRow("Rest for new routines",end=clock(p.rest.toLong())){reset=true}
            ItemRow("Daily reminder",if(p.reminder<0)"Off" else "Around "+String.format(Locale.US,"%02d:%02d",p.reminder/60,p.reminder%60)) {
                if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else time()
            }
            if(p.reminder>=0) TextButton({vm.prefs(p.copy(reminder=-1))}){Text("Disable reminder")}
        }
        Gap(20);Title("App updates");Gap()
        UpdatePanel(vm, b)
        Gap(20);Title("Privacy & data");Gap()
        Panel {
            Toggle("App lock",p.locked){enabled->
                if (activity == null) {
                    vm.message = "Reopen Settings to change the app lock."
                } else {
                    authenticate(activity) { vm.unlocked=true;vm.prefs(p.copy(locked=enabled)) }
                }
            }
            Hint("Use biometrics or your phone’s screen lock. Your journal is stored in private app storage.")
            Gap();Line()
            ItemRow("Export encrypted backup","Includes meals and private photos"){export.launch("Kivo-${LocalDate.now()}.setbook")}
            ItemRow("Restore from backup"){restore.launch(arrayOf("*/*"))}
            Hint("Back up before uninstalling or switching phones. There’s no automatic cloud sync.")
        }
        Gap(20);Hint("Kivo ${BuildConfig.VERSION_NAME}  ·  Personal use")
        Hint("Built-in movement guides work offline. Online GIFs and photos come from Exercise Library and Free Exercise DB.")
    }
}

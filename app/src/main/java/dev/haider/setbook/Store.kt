package dev.haider.setbook

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.File

class Store(context:Context):SQLiteOpenHelper(context,"setbook.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE journal (id TEXT PRIMARY KEY, payload TEXT NOT NULL)")
    }
    override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int)=error("Unknown schema")
    fun load():Book {
        var state=Book()
        val workouts=mutableListOf<Workout>()
        val checks=mutableListOf<Entry>()
        val foods=mutableMapOf<java.time.LocalDate,List<Food>>()
        var runProgram:RunProgram?=null
        val runAttempts=mutableListOf<RunAttempt>()
        var draft:Workout?=null
        readableDatabase.rawQuery("SELECT id,payload FROM journal",null).use { c->
            while(c.moveToNext()) {
                val data=JSONObject(c.getString(1))
                when(c.getString(0).first()) {
                    'm'->state=data.book()
                    'a'->draft=data.workout()
                    'w'->workouts.add(data.workout())
                    'e'->checks.add(data.entry())
                    'f'->foods += data.foodRecord()
                    'q'->runProgram=data.runProgram()
                    'c'->runAttempts.add(data.runAttempt())
                }
            }
        }
        return state.copy(food=foods,active=draft,history=workouts.sortedByDescending { it.end },entries=checks.associateBy { it.day },
            running=RunData(runProgram ?: state.running.program,runAttempts))
    }
    // Persist only changed records. A set log writes the draft, never the photo library or past sessions.
    fun write(old:Book?,s:Book) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            fun put(id:String,data:JSONObject?) {
                if(data==null) db.delete("journal","id=?",arrayOf(id))
                else db.execSQL("INSERT OR REPLACE INTO journal VALUES (?,?)", arrayOf(id,data.toString()))
            }
            if(old==null) db.delete("journal",null,null)
            if(old==null || s.week!==old.week || s.routines!==old.routines || s.dates!==old.dates ||
                s.stars!==old.stars || s.custom!==old.custom || s.prefs!=old.prefs || s.running.program!=old.running.program) put("meta",s.meta())
            if(old?.active!==s.active) put("active",s.active?.json())
            if(old?.history!==s.history) {
                val before=old?.history.orEmpty().associateBy { it.started }
                val after=s.history.associateBy { it.started }
                (before.keys-after.keys).forEach { put("w$it",null) }
                after.forEach { (id,w)->if(before[id]!=w) put("w$id",w.json()) }
            }
            if(old?.entries!==s.entries) {
                (old?.entries.orEmpty().keys-s.entries.keys).forEach { put("e$it",null) }
                s.entries.forEach { (day,e)->if(old?.entries?.get(day)!=e) put("e$day",e.json()) }
            }
            if (old?.food !== s.food) {
                (old?.food.orEmpty().keys - s.food.keys).forEach { put("f$it",null) }
                s.food.forEach { (day, items) ->
                    if (old?.food?.get(day) != items) put("f$day", foodRecord(day, items))
                }
            }
            if(old?.running?.program!=s.running.program) put("qprogram",s.running.program?.json())
            if(old?.running?.attempts!==s.running.attempts) {
                val before=old?.running?.attempts.orEmpty().associateBy { it.id }
                val after=s.running.attempts.associateBy { it.id }
                (before.keys-after.keys).forEach { put("c$it",null) }
                after.forEach { (id,attempt)->if(before[id]!=attempt) put("c$id",attempt.json()) }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
fun Context.pictures()=File(filesDir,"photos").apply { mkdirs() }
class Coach(app:Application) {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    val loaded=CompletableDeferred<Unit>()
    var route by mutableStateOf("")
    var routeId by mutableStateOf("")
    private data class Write(val book:Book,val result:CompletableDeferred<Unit>?=null)
    private val db=Store(app)
    private val queue=Channel<Write>(Channel.UNLIMITED)
    private var pendingWrites by mutableIntStateOf(0)
    val saving get() = pendingWrites > 0
    var book by mutableStateOf<Book?>(null)
        private set
    var failure by mutableStateOf<String?>(null)
    var unlocked by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    init {
        scope.launch {
            var saved=try { withContext(Dispatchers.IO) { db.load() } }
            catch(e:Exception) { failure="Could not read your journal. Your files have been left untouched."; loaded.complete(Unit);return@launch }
            book=saved
            loaded.complete(Unit)
            withContext(Dispatchers.IO) { Controls.sync(app,saved) }
            for(write in queue) {
                val next=write.book
                try {
                    withContext(Dispatchers.IO) {
                        db.write(saved,next)
                        if(saved.entries!==next.entries) (saved.photos()-next.photos()).forEach { File(app.pictures(),it).delete() }
                    }
                    if(saved.prefs.reminder!=next.prefs.reminder) Reminder.schedule(app,next.prefs.reminder)
                    if(saved.running.program!=next.running.program) RunPlanReminder.schedule(app,next.running.program)
                    if(saved.active!=next.active || saved.prefs!=next.prefs || saved.dates!==next.dates ||
                       saved.week!==next.week || saved.history!==next.history) {
                        withContext(Dispatchers.IO) { Controls.sync(app,next) }
                    }
                    saved=next
                    failure=null
                } catch(e:Exception) { failure="Could not save changes. Check free space and retry." }
                finally { pendingWrites--; write.result?.complete(Unit) }
            }
        }
    }
    fun change(s:Book) {
        book=s
        pendingWrites++
        queue.trySend(Write(s))
    }
    suspend fun saveFromRemote(s:Book) {
        book=s
        val result=CompletableDeferred<Unit>()
        pendingWrites++
        queue.send(Write(s,result))
        result.await()
    }
    fun save(w:Workout)=change(book!!.copy(active=w))
    fun prefs(p:Prefs)=change(book!!.copy(prefs=p))
}

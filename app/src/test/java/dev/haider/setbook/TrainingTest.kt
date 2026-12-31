package dev.haider.setbook

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TrainingTest {
    private val mon=LocalDate.of(2026,6,8)
    private val base=Book()
    private val press=base.begin(mon,1000).active!!
    @Test fun plansAndLibrary() {
        assertEquals(mon,mon.plusDays(6).monday())
        assertTrue(library.size>=50)
        assertEquals(library.size,library.distinctBy {it.name}.size)
        assertTrue(starter.flatMap {it.moves}.all {move->library.any {it.name==move.name}})
    }
    @Test fun dateOverridesAndCopy() {
        val rest=base.schedule(mon,Routine(),false)
        assertTrue(rest.plan(mon).moves.isEmpty())
        assertEquals(starter.first(),rest.plan(mon.plusWeeks(1)))
        assertTrue(rest.duplicate(mon).plan(mon.plusWeeks(1)).moves.isEmpty())
        assertEquals("Pull day",rest.swap(mon,mon.plusDays(1)).plan(mon).title)
        assertEquals("Legs",rest.schedule(mon,starter[2],true).plan(mon.plusWeeks(4)).title)
    }
    @Test fun restTimerAndUndo() {
        val logged=press.mark(0,2000)
        assertEquals(92000L,logged.until)
        assertEquals(1,logged.count)
        assertEquals(0L,logged.mark(0,2100).until)
        assertEquals(0,logged.mark(0,2100).count)
        assertEquals("01:12",clock(72))
    }
    @Test fun onlyLoggedSetsCount() {
        val w=press.edit(listOf(Lift(62.5,8),Lift(100.0,8))).mark(0,1000)
        assertEquals(500.0,w.volume,0.001)
        val saved=base.copy(active=w).finish(10000)
        assertNull(saved.active)
        val next=saved.begin(mon.plusWeeks(1),20000).active!!
        assertTrue(next.current.lifts.all {it.kg==62.5 && !it.done})
        assertEquals(listOf("Bench press"),saved.records(next.edit(listOf(Lift(65.0,5,true)))))
    }
    @Test fun invalidFinishRejected() {
        assertTrue(runCatching {base.copy(active=press).finish(2500)}.isFailure)
    }
    @Test fun poundsRoundTrip() {
        val p=Prefs(pounds=true)
        assertEquals(75.0,p.toKg(p.display(75.0).toDouble()),.005)
    }
    @Test fun snapshotPreservesDraftAndHistory() {
        val s=base.copy(active=press.mark(0,3000),history=listOf(press.copy(end=60000)),prefs=Prefs(true,true,true,900,2),
            entries=mapOf(mon to Entry(mon,72.4,note="A & B\nC")),dates=mapOf(mon to Routine()),stars=setOf("Squat"),
            custom=listOf(Exercise("Test","Arms","Band","Cue")))
        assertEquals(s,JSONObject(s.snapshot().toString()).snapshot())
    }
    @Test fun badPathRejected() {
        val broken=Entry(mon,pictures=listOf("../name","","")).json()
        assertTrue(runCatching {broken.entry()}.isFailure)
    }
    @Test fun encryptedBackupRoundTripAndFailureIsolation() {
        val dir=Files.createTempDirectory("setbook-test").toFile()
        try {
            val file=File(dir,"${UUID.randomUUID()}.jpg").apply {writeText("sample picture")}
            val s=base.copy(entries=mapOf(mon to Entry(mon,note="private note",pictures=listOf(file.name,"",""))))
            val buf=ByteArrayOutputStream()
            Backup.export(s,dir,"test passphrase",buf)
            val bytes=buf.toByteArray()
            assertFalse(String(bytes).contains("private note"))
            fun restore(pass:String)=Backup.restore(dir,pass,ByteArrayInputStream(bytes))
            assertTrue(runCatching {restore("wrong password")}.isFailure)
            val restored=restore("test passphrase")
            assertEquals("private note",restored.entries.getValue(mon).note)
            assertEquals("sample picture",File(dir,restored.photos().single()).readText())
            bytes[bytes.lastIndex]=(bytes.last()+1).toByte()
            assertTrue(runCatching {restore("test passphrase")}.isFailure)
            assertEquals(2,dir.list()!!.size)
        } finally {dir.deleteRecursively()}
    }
    @Test fun suggestionsNeedTwoSeparateCompleteDays() {
        val ready = Move("Bench press", List(3) {Lift(60.0,8)})
        val old = press.copy(moves=listOf(ready.copy(lifts=ready.lifts.map {it.copy(done=true)})))
        val both = base.copy(history=listOf(old,old.copy(day=mon.minusWeeks(1))))
        assertEquals(Progression(62.5,8,true),both.suggestion(ready))
        assertNull(base.copy(history=listOf(old,old)).suggestion(ready))
        assertNull(both.copy(history=listOf(old.mark(0,1000),old.copy(day=mon.minusWeeks(1)))).suggestion(ready))
        assertNull(both.copy(prefs=Prefs(suggest=false)).suggestion(ready))
        assertNull(both.suggestion(ready.copy(lifts=listOf(Lift(60.0,8,true)))))
        assertNull(both.suggestion(ready.copy(lifts=List(3) {Lift(60.0,9)})))
    }
    @Test fun lighterLoadsProgressByReps() {
        val rows=Move("Lateral raise",List(2){Lift(7.5,12)})
        val done=press.copy(moves=listOf(rows.copy(lifts=rows.lifts.map {it.copy(done=true)})))
        val b=base.copy(history=listOf(done,done.copy(day=mon.minusWeeks(1))))
        assertEquals(Progression(7.5,13,false),b.suggestion(rows))
    }
    @Test fun delayedRemoteCommandsAreIgnored() {
        val b=base.copy(active=press,prefs=Prefs(controls=true))
        val logged=b.remoteAction(press.token(),"log",5000)
        assertEquals(1,logged.active!!.count)
        assertEquals(logged,logged.remoteAction(press.token(),"log",5100))
        assertEquals(b,b.remoteAction(press.copy(started=3).token(),"log",5100))
        val more=logged.remoteAction(logged.active.token(),"extend",5500)
        assertEquals(110000L,more.active!!.until)
        assertEquals(0L,more.remoteAction(more.active.token(),"skip",5600).active!!.until)
        val next=logged.remoteAction(logged.active.token(),"next",5500)
        assertEquals(1,next.active!!.index)
    }
    @Test fun privacyBlocksRemoteLogging() {
        for(p in listOf(Prefs(),Prefs(locked=true,controls=true))) {
            val b=base.copy(active=press,prefs=p)
            assertEquals(b,b.remoteAction(press.token(),"log",12345))
        }
    }
    @Test fun foodEntriesAndThemesRoundTrip() {
        val a=Food("Porridge","Breakfast",300,10,50,7)
        val items=listOf(a,Food("Egg","Snack",70,6,0,5))
        val b=base.copy(prefs=Prefs(style="Editorial",kcalGoal=2100,proteinGoal=120))
            .updateFood(mon,items).updateFood(mon.plusDays(1),listOf(a))
        assertEquals(Food("Total","",370,16,50,12),b.food.getValue(mon).totals())
        assertEquals(b,JSONObject(b.snapshot().toString()).snapshot())
        assertEquals(mapOf(mon to items),b.updateFood(mon.plusDays(1),emptyList()).food)
    }
    @Test fun oldBackupOpensWithPrivateDefaults() {
        val data=base.copy(active=press).snapshot()
        data.remove("food")
        for (key in listOf("style","controls","suggest","kcalGoal","proteinGoal")) data.getJSONObject("prefs").remove(key)
        assertEquals(base.copy(active=press),data.snapshot())
    }
    @Test fun remoteNextSkipsCompletedExercisesAndWraps() {
        val full=press.current.copy(lifts=press.current.lifts.map { it.copy(done=true) })
        val w=press.copy(moves=listOf(full,press.moves[1],press.moves[2]))
        val b=base.copy(active=w,prefs=Prefs(controls=true))
        val next=b.remoteAction(w.token(),"next",10000)
        assertEquals(2,next.active!!.index)
        val back=next.remoteAction(next.active.token(),"next",11000)
        assertEquals(1,back.active!!.index)
        val logged=b.remoteAction(w.token(),"log",12000)
        assertTrue(logged.active!!.moves[1].lifts.first().done)
        assertEquals(w.count+1,logged.active.count)
    }
    @Test fun notificationCannotLogAfterWeightChanges() {
        val other=press.edit(press.current.lifts.replace(0,Lift(90.0,8)))
        val b=base.copy(active=other,prefs=Prefs(controls=true))
        assertSame(b,b.remoteAction(press.token(),"log",10000))
    }
    @Test fun progressionRespectsPoundUnits() {
        val p=Prefs(pounds=true)
        val lift=Lift(p.toKg(125.0),8)
        val set=Move("Bench press",List(3){lift.copy(done=true)})
        val w=press.copy(moves=listOf(set))
        val b=base.copy(prefs=p,history=listOf(w,w.copy(day=mon.minusDays(7))))
        val offer=b.suggestion(Move("Bench press",List(3){lift}))!!
        assertEquals("130",p.display(offer.kg))
    }
}

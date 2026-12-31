package dev.haider.setbook

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RunningTest {
    private val monday=LocalDate.of(2026,6,8)
    @Test fun allTracksExpandToThirtyDeterministicDays() {
        for(track in RunTrack.entries) {
            val p=RunPreferences(startDate=monday,track=track)
            val first=RunPlanGenerator.schedule(p)
            assertEquals(30,first.size)
            assertEquals(first,RunPlanGenerator.schedule(p))
            assertEquals((1..30).toList(),first.map { it.dayNumber })
            assertEquals(monday,first.first().date)
            assertEquals(monday.plusDays(29),first.last().date)
            assertEquals(RunKind.REST,first[28].kind)
            assertEquals(RunKind.COMPARISON,first[29].kind)
            assertEquals(13,first.count { it.recipe!=null })
            assertTrue(first.filter { it.recipe!=null }.all { it.recipe!!.flattened().all { phase->phase.seconds>0 } })
        }
    }
    @Test fun recipeExamplesAndPhaseSumsMatchSpecification() {
        val easy1=RunPlanGenerator.template(RunTrack.EASY,1).recipe!!
        val easy13=RunPlanGenerator.template(RunTrack.EASY,13).recipe!!
        val medium6=RunPlanGenerator.template(RunTrack.MEDIUM,6).recipe!!
        val ultra27=RunPlanGenerator.template(RunTrack.ULTRA_HARD,27).recipe!!
        assertEquals(23*60+30,easy1.totalSeconds)
        assertEquals(25*60,easy13.totalSeconds)
        assertEquals(28*60,medium6.totalSeconds)
        assertEquals(52*60+30,ultra27.totalSeconds)
        assertEquals(6,medium6.phases.count { it.movement==RunMovement.RUN })
        assertEquals(20,medium6.phases.first { it.movement==RunMovement.RUN }.seconds)
        assertEquals(100,medium6.phases.first { it.movement==RunMovement.JOG }.seconds)
        assertEquals(listOf(RunMovement.WALK,RunMovement.JOG),easy1.phases.take(2).map { it.movement })
    }
    @Test fun lighterOverlayKeepsTwoSeparatedRunsPerWeekAndDayThirty() {
        val p=RunPreferences(startDate=monday,mode=RunMode.LIGHT_OVERLAY)
        val days=RunPlanGenerator.schedule(p)
        for(week in 0..3) assertEquals(2,days.count { (it.dayNumber-1)/7==week && it.recipe!=null })
        assertEquals(RunKind.COMPARISON,days.last().kind)
        val runDates=days.filter { it.recipe!=null }.map { it.date }
        assertTrue(runDates.zipWithNext().all { (a,b)->b.toEpochDay()-a.toEpochDay()>=2 })
    }
    @Test fun availabilityRestAndHeavyLegConstraintsShiftOnlyCardio() {
        val p=RunPreferences(startDate=monday,daysAvailable=setOf(1,3,5,6),protectedRestDays=setOf(6),heavyLegDays=setOf(6))
        val schedule=RunPlanGenerator.schedule(p)
        val dates=schedule.filter { it.recipe!=null }
        assertTrue(dates.all { it.date.dayOfWeek.value in p.daysAvailable && it.date.dayOfWeek.value !in p.protectedRestDays })
        assertTrue(dates.zipWithNext().all { (a,b)->b.date.toEpochDay()-a.date.toEpochDay()>=2 })
        assertTrue(dates.filter { it.kind==RunKind.MIXED }.none { it.date.dayOfWeek.value==6 || it.date.minusDays(1).dayOfWeek.value==6 || it.date.plusDays(1).dayOfWeek.value==6 })
        assertEquals((1..30).toList(),schedule.map { it.dayNumber })
    }
    @Test fun recentCompletedRunsAreConsideredAndImpossibleDatesRejected() {
        val schedule=RunPlanGenerator.schedule(RunPreferences(startDate=monday),setOf(monday))
        assertTrue(schedule.filter { it.recipe!=null }.none { kotlin.math.abs(it.date.toEpochDay()-monday.toEpochDay())<2 })
        assertTrue(runCatching { RunPlanGenerator.schedule(RunPreferences(startDate=LocalDate.MAX)) }.isFailure)
    }
    @Test fun pauseSkipRepeatAndTrackChangesPreserveOriginalAttemptsAndDays() {
        val original=RunPlanGenerator.enroll(RunPreferences(startDate=monday))
        val completed=original.copy(schedule=original.schedule.map { if(it.dayNumber==1) it.copy(status=RunStatus.COMPLETED) else it })
        val shifted=RunPlanGenerator.pause(completed,7,monday)
        assertEquals(monday,shifted.schedule.first { it.dayNumber==1 }.date)
        assertEquals(monday.plusDays(9),shifted.schedule.first { it.dayNumber==3 }.date)
        assertEquals(RunStatus.COMPLETED,shifted.schedule.first { it.dayNumber==1 }.status)
        val skipped=RunPlanGenerator.skip(original,"day-3")
        assertEquals(RunStatus.SKIPPED,skipped.schedule.first { it.id=="day-3" }.status)
        val repeated=RunPlanGenerator.repeatWeek(original,1)
        assertEquals(37,repeated.schedule.size)
        assertEquals(1,repeated.schedule.maxOf { it.repeatIndex })
        assertNotEquals(repeated.schedule.first { it.dayNumber==1 && it.repeatIndex==0 }.date,
            repeated.schedule.first { it.dayNumber==1 && it.repeatIndex==1 }.date)
        val changed=RunPlanGenerator.changeFutureTrack(original,RunTrack.MEDIUM,monday)
        assertEquals(RunTrack.MEDIUM,changed.preferences.track)
        assertEquals(RunTrack.EASY,original.preferences.track)
        assertEquals(28*60,changed.schedule.first { it.dayNumber==1 }.recipe!!.totalSeconds)
    }
    @Test fun customValidationOmitsZeroPhasesAndRejectsInvalidInputs() {
        val recipe=RunPlanGenerator.custom(0,60,0,30,2,0)
        assertEquals(180,recipe.totalSeconds)
        assertTrue(recipe.flattened().none { it.seconds<=0 })
        assertEquals(4,recipe.phases.size)
        assertTrue(runCatching { RunPlanGenerator.custom(0,0,0,0,2,0) }.isFailure)
        assertTrue(runCatching { RunPlanGenerator.custom(-1,60,0,0,2,0) }.isFailure)
    }
    @Test fun monotonicEnginePausesSkipsSwitchesAndCatchesLateCallbacks() {
        var now=0L
        val recipe=RunRecipe(0,listOf(RunPhase(RunMovement.WALK,2,1),RunPhase(RunMovement.JOG,3,1),RunPhase(RunMovement.RUN,2,1)),0)
        val engine=IntervalEngine(recipe,MonotonicClock { now })
        now=900;engine.pause();now=20_000
        assertEquals(1100,engine.state().remainingMillis)
        assertEquals(900,engine.state().activeMillis)
        engine.start();now+=1100
        assertEquals(RunMovement.JOG,engine.advance().single().let { engine.current()!!.movement })
        now+=1250
        val walk=engine.switchToWalk()!!
        assertEquals(RunMovement.WALK,walk.movement)
        assertEquals(1750,engine.state().remainingMillis)
        now+=20_000
        val reached=engine.advance()
        assertTrue(engine.state().done)
        assertEquals(2,reached.size)
    }
    @Test fun multiplePausesAndSkipDoNotCreditUnelapsedPhaseTime() {
        var now=50L
        val engine=IntervalEngine(RunRecipe(0,listOf(RunPhase(RunMovement.JOG,10),RunPhase(RunMovement.WALK,5)),0),MonotonicClock { now })
        now+=2000;engine.pause();now+=60_000;engine.start();now+=1000;engine.pause()
        assertEquals(3000,engine.state().activeMillis)
        engine.start();now+=1000
        assertEquals(RunMovement.WALK,engine.skip()!!.movement)
        val next=engine.skip()
        assertEquals(null,next)
        assertTrue(engine.state().done)
        assertEquals(4000,engine.state().activeMillis)
    }
    @Test fun restoredEngineUsesCheckpointAndNotTheWallClockGap() {
        var now=10_000L
        val recipe=RunRecipe(0,listOf(RunPhase(RunMovement.JOG,100)),0)
        val saved=IntervalEngine(recipe,MonotonicClock { now })
        now+=12_500
        val checkpoint=saved.checkpoint()
        val active=saved.state().activeMillis
        val restored=IntervalEngine(recipe,MonotonicClock { now },checkpoint.first,checkpoint.second,false,active)
        assertEquals(saved.state().remainingMillis,restored.state().remainingMillis)
        now+=1000
        assertEquals(1000,restored.state().activeMillis-active)
    }
    @Test fun runDataBackupCodecIsAdditiveAndPreservesStrengthAndPhotoRecords() {
        val recipe=RunPlanGenerator.template(RunTrack.MEDIUM,6).recipe!!
        val program=RunPlanGenerator.enroll(RunPreferences(startDate=monday,track=RunTrack.MEDIUM))
        val attempt=RunAttempt(scheduledId="day-6",dayNumber=6,recipe=recipe,startedAt=1234,localDate=monday.plusDays(5),
            status=RunStatus.PARTIAL,phaseResults=listOf(PhaseResult(1,1,RunMovement.WALK,RunMovement.WALK,44_000,true)))
        val draft=Book().begin(monday,1000).active!!.mark(0,2000)
        val book=Book(week=starter,dates=mapOf(monday to routine("Saved upper","Bench press")),
            history=listOf(draft.copy(end=60000)),running=RunData(program,listOf(attempt)),
            entries=mapOf(monday to Entry(monday,72.0,waist=80.0,note="private note",pictures=listOf("11111111-1111-1111-1111-111111111111.jpg","",""))))
        val restored=JSONObject(book.snapshot().toString()).snapshot()
        assertEquals(book,restored)
        val old=book.snapshot().put("runAttempts",org.json.JSONArray()).also { it.remove("runProgram");it.getJSONObject("prefs").remove("hideBodyMetrics") }
        assertEquals(RunData(),JSONObject(old.toString()).snapshot().running)
    }
}

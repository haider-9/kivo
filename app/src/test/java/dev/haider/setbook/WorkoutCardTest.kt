package dev.haider.setbook

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WorkoutCardTest {
    private val workout = Workout("Tuesday", LocalDate.of(2026, 6, 9), 1000, listOf(
        Move("Squat", listOf(Lift(60.0, 8), Lift(65.0, 6))),
        Move("Leg press", listOf(Lift(90.0, 8, true))),
        Move("Calf raise", listOf(Lift(0.0, 12)))
    ))
    private val book = Book(active = workout, prefs = Prefs(controls = true))

    @Test fun cardAndActionsAgreeOnTheSetAndNextExercise() {
        val card = book.workoutCard(2000)!!
        assertEquals("Squat", card.title)
        assertEquals("Set 1/2 · 60 kg × 8", card.details)
        assertEquals("Calf raise", card.following?.name)
        assertEquals("12 reps", card.following?.target)
        val switched = book.remoteAction(workout.token(), "next", 3000)
        assertEquals(card.following, switched.workoutCard(3000)!!.current)
        assertEquals(card.current, switched.workoutCard(3000)!!.following)
        val logged = book.remoteAction(workout.token(), "log", 4000)
        assertEquals("Set 2/2 · 65 kg × 6", logged.workoutCard(4001)!!.details)
        assertTrue(logged.workoutCard(4001)!!.resting)
        assertFalse(logged.workoutCard(94000)!!.resting)
    }

    @Test fun lastExerciseAndCompletedSessionNeverLoopBackToThemselves() {
        val rest = workout.mark(0, 2000).mark(1, 3000)
        val last = book.copy(active = rest)
        val card = last.workoutCard(4000)!!
        assertEquals("Next · Calf raise", card.title)
        assertNull(card.following)
        assertSame(last, last.remoteAction(rest.token(), "next", 4000))
        val all = last.remoteAction(rest.token(), "log", 95000).workoutCard(96000)!!
        assertEquals("All sets logged", all.title)
        assertNull(all.current)
        assertNull(all.following)
        assertFalse(all.resting)
    }

    @Test fun disabledOrLockedWorkoutsNeverHaveACard() {
        assertNull(book.copy(active = null).workoutCard(2000))
        assertNull(book.copy(prefs = Prefs()).workoutCard(2000))
        assertNull(book.copy(prefs = Prefs(controls = true, locked = true)).workoutCard(2000))
        val pounds = book.copy(prefs = book.prefs.copy(pounds = true))
        assertEquals("132.28 lb × 8", pounds.workoutCard(2000)?.current?.target)
    }

    @Test fun extensionsSkipsAndSupersededAlarmsCannotProduceAStaleAlert() {
        val rest = workout.mark(0, 2000)
        val key = rest.restKey()
        assertFalse(rest.restJustEnded(key, rest.until - 1))
        assertTrue(rest.restJustEnded(key, rest.until))
        assertFalse(rest.restJustEnded(null, rest.until))
        assertFalse(rest.restJustEnded(key, rest.until + 61000))
        assertFalse(rest.copy(started = 2000).restJustEnded(key, rest.until))
        val updated = book.copy(active = rest)
        val extended = updated.remoteAction(rest.token(), "extend", 3000).active!!
        assertFalse(extended.restJustEnded(key, extended.until))
        val skipped = updated.remoteAction(rest.token(), "skip", 4000).active!!
        assertFalse(skipped.restJustEnded(key, rest.until))
    }
}

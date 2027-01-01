package dev.haider.setbook

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlansTest {
    private val monday = LocalDate.of(2026, 6, 8)

    @Test fun onlineGuidesUseTheCatalogGifAndEquipment() {
        val row = JSONObject("""{"name":"barbell bench press","gif":"EIeI8Vf.gif","equipment":["barbell"],"instructions":["Press"]}""")
        val exercise = row.onlineExercise()
        assertEquals("EIeI8Vf", exercise.onlineGif)
        assertEquals("barbell", exercise.equipment)
        assertEquals("Press", exercise.cue)
        row.put("gif", "../../other.gif")
        assertThrows(IllegalArgumentException::class.java) { row.onlineExercise() }
    }

    @Test fun eachGymLevelBuildsAnEditableWeekAndUsesItsRestTimer() {
        for (level in GymLevel.entries) {
            for (strength in listOf(false, true)) {
                val days = GymPlan(level, 45, strength).week()
                assertEquals(7, days.size)
                assertEquals(level.sessions, days.count { it.moves.isNotEmpty() })
                assertTrue(days.last().moves.isEmpty())
                val rest = level.rest + if (strength) 30 else 0
                val book = Book(week = days)
                val session = book.begin(monday, 100L).active!!
                val after = session.mark(0, 2300L)
                assertEquals(2300L + rest * 1000L, after.until)
                assertEquals(100L, after.started)
                assertEquals(0L, after.mark(0, 2500L).until)
                val edited = days.first().copy(title = "My Monday", moves = days.first().moves.drop(1))
                val next = book.schedule(monday, edited, true)
                assertEquals(edited, next.plan(monday.plusWeeks(1)))
                assertEquals(days.drop(1), next.week.drop(1))
            }
        }
    }

    @Test fun libraryAndGeneratedWorkoutsHaveBundledGuides() {
        assertEquals(library.map { it.name }.toSet(), exerciseMedia.keys)
        for (level in GymLevel.entries) {
            val moves = GymPlan(level, 75, false).week().flatMap { it.moves }
            assertTrue(moves.all { it.name in exerciseMedia && it.sets == level.sets })
        }
        val assets = java.io.File("src/main/assets/motion").takeIf { it.exists() }
            ?: java.io.File("app/src/main/assets/motion")
        exerciseMedia.values.forEach {
            val file = assets.resolve(it.illustration + ".gif")
            assertTrue(file.isFile)
            val header = file.inputStream().use { input -> input.readNBytes(10) }
            assertEquals("GIF", String(header, 0, 3))
            // The GIF logical screen size is stored as little-endian words at offsets 6 and 8.
            fun size(offset: Int) = (header[offset].toInt() and 255) or ((header[offset + 1].toInt() and 255) shl 8)
            assertEquals(file.name, illustrationRatio, size(6).toFloat() / size(8), 0.001f)
        }
    }

    @Test fun personalizedRunningPreservesWarmupRecoveryAndGymDates() {
        val book = Book(dates = mapOf(monday to routine("My lift", "Squat")))
        for (track in RunTrack.entries) {
            val prefs = RunPreferences(RunMode.RUNNING_ONLY, monday, track, effortLimit = 30)
            val program = RunPlanGenerator.enroll(prefs)
            val updated = book.copy(running = RunData(program))
            assertEquals(book.week, updated.week)
            assertEquals(book.dates, updated.dates)
            assertTrue(program.schedule.none { it.kind == RunKind.STRENGTH })
            for (day in program.schedule) {
                val recipe = day.recipe ?: continue
                assertEquals(RunPlanGenerator.template(track, day.dayNumber).recipe!!.totalSeconds, recipe.totalSeconds)
                assertEquals(300, recipe.warmupSeconds)
                assertEquals(300, recipe.cooldownSeconds)
                recipe.phases.groupBy { it.round }.values.forEach { round ->
                    assertEquals(30, round.filter { it.movement != RunMovement.WALK }.sumOf { it.seconds })
                    assertTrue(round.all { it.seconds > 0 })
                }
            }
            assertEquals(program.schedule.first().recipe, program.schedule.last().recipe)
        }
    }

    @Test fun profileAndBothPlansSurviveBackupAndOlderRecordsLoad() {
        val preferences = Prefs(profile = TrainingProfile(28, 72.4, 175.0, "Prefer not to say"),
            gymPlan = GymPlan(GymLevel.MODERATE, 45, true))
        val program = RunPlanGenerator.enroll(RunPreferences(RunMode.RUNNING_ONLY, monday, effortLimit = 60))
        val book = Book(week = preferences.gymPlan!!.week(), prefs = preferences, running = RunData(program))
        val json = JSONObject(book.snapshot().toString())
        assertEquals(book, json.snapshot())
        json.getJSONObject("prefs").apply { remove("gymPlan"); remove("profile") }
        json.getJSONObject("runProgram").getJSONObject("preferences").remove("effortLimit")
        val old = json.snapshot()
        assertNull(old.prefs.profile)
        assertNull(old.prefs.gymPlan)
        assertEquals(book.week, old.week)
        assertEquals(0, old.running.program!!.preferences.effortLimit)
    }
}

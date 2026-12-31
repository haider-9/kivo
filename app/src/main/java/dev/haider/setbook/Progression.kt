package dev.haider.setbook

import java.time.LocalDate
import kotlin.math.abs

data class Food(val name: String, val meal: String, val kcal: Int, val protein: Int = 0,
                val carbs: Int = 0, val fat: Int = 0)

fun List<Food>.totals() = Food("Total", "", sumOf { it.kcal }, sumOf { it.protein },
    sumOf { it.carbs }, sumOf { it.fat })

fun Book.updateFood(day: LocalDate, items: List<Food>) =
    copy(food = if (items.isEmpty()) food - day else food + (day to items))

// Require two separate training days at the same load, with every planned rep logged.
// Offer one increment, never change the routine or completed lifts automatically.
data class Progression(val kg: Double, val reps: Int, val moreWeight: Boolean)
fun Book.suggestion(move: Move): Progression? {
    if (!prefs.suggest || move.lifts.isEmpty() || move.lifts.any { it.done }) return null
    val target = move.lifts.first()
    if (move.lifts.any { it != target }) return null
    val recent = history.asSequence().filter { it.moves.any { m -> m.name == move.name } }
        .distinctBy { it.day }.take(2).toList()
    if (recent.size < 2) return null
    val good = recent.all { w ->
        val rows = w.moves.singleOrNull { it.name == move.name }?.lifts ?: return@all false
        rows.size >= move.lifts.size && rows.all {
            it.done && it.reps >= target.reps && abs(it.kg - target.kg) < .001
        }
    }
    if (!good) return null
    val step = prefs.toKg(if (prefs.pounds) 5.0 else 2.5)
    return when {
        step <= target.kg * .05 && target.kg + step <= prefs.toKg(3000.0) ->
            Progression(target.kg + step, target.reps, true)
        target.reps < 30 -> Progression(target.kg, target.reps + 1, false)
        else -> null
    }
}

fun Workout.openMove(): Int? = (0 until moves.size).map { (index + it) % moves.size }
    .firstOrNull { moves[it].lifts.any { l -> !l.done } }

// Bind each PendingIntent to a particular session, exercise, pending set and deadline.
fun Workout.token(): String = listOf(started, index, count, until, current.lifts.indexOfFirst { !it.done },
    moves.hashCode()).joinToString("/")
fun Book.remoteAction(token: String, action: String, now: Long): Book {
    val w = active ?: return this
    if (!prefs.controls || prefs.locked || w.token() != token) return this
    val next = when (action) {
        "log" -> {
            val moveIndex = w.openMove() ?: return this
            val move = w.moves[moveIndex]
            w.copy(index = moveIndex).mark(move.lifts.indexOfFirst { !it.done }, now)
        }
        "extend" -> w.copy(until = maxOf(w.until, now) + 15000)
        "skip" -> w.copy(until = 0)
        "next" -> {
            val showing = w.openMove() ?: return this
            val candidate = w.copy(index = (showing + 1) % w.moves.size)
            candidate.copy(index = candidate.openMove() ?: return this)
        }
        else -> return this
    }
    return copy(active = next)
}

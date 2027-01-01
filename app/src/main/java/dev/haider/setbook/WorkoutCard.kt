package dev.haider.setbook

// The row shown on the phone must be exactly the one a notification action will log.
internal data class CardSet(val name: String, val row: Int, val sets: Int, val target: String) {
    val label get() = "Set ${row + 1}/$sets"
}

internal data class WorkoutCard(
    val current: CardSet?, val following: CardSet?, val resting: Boolean, val firstAfterSwitch: Boolean
) {
    val title get() = when {
        current == null -> "All sets logged"
        firstAfterSwitch -> "Next · ${current.name}"
        else -> current.name
    }
    val details get() = current?.let { "${it.label} · ${it.target}" } ?: "Open Kivo to finish and save"
    val brief get() = if (current != null && following != null && !firstAfterSwitch)
        "${current.label} · Next: ${following.name}" else details
}

internal fun Workout.followingMove(showing: Int): Int? =
    (1 until moves.size).asSequence().map { (showing + it) % moves.size }
        .firstOrNull { moves[it].lifts.any { lift -> !lift.done } }

internal fun Book.workoutCard(now: Long): WorkoutCard? {
    val w = active ?: return null
    if (!prefs.controls || prefs.locked) return null
    fun pending(i: Int): CardSet {
        val move = w.moves[i]
        val row = move.lifts.indexOfFirst { !it.done }
        val lift = move.lifts[row]
        val target = if (lift.kg == 0.0) "${lift.reps} reps"
            else "${prefs.display(lift.kg)} ${prefs.unit} × ${lift.reps}"
        return CardSet(move.name, row, move.lifts.size, target)
    }
    val showing = w.openMove() ?: return WorkoutCard(null, null, false, false)
    return WorkoutCard(pending(showing), w.followingMove(showing)?.let(::pending), w.until > now, showing != w.index)
}

// Rest extensions, skips and later sessions supersede old alarms. Never replay a stale buzz on boot.
internal fun Workout.restKey() = "$started/$until"
internal fun Workout.restJustEnded(pending: String?, now: Long): Boolean =
    until > 0 && pending == restKey() && now - until in 0L..60_000L && openMove() != null

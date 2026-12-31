package dev.haider.setbook

data class TrainingProfile(val age: Int, val kg: Double, val heightCm: Double, val gender: String) : java.io.Serializable {
    init {
        require(age in 1..120 && kg in 1.0..1000.0 && heightCm in 30.0..300.0 && gender.isNotBlank())
    }
}

enum class GymLevel(val title: String, val sessions: Int, val sets: Int, val rest: Int) {
    BEGINNER("Beginner", 3, 2, 90),
    EASY("Easy", 3, 3, 75),
    MODERATE("Moderate", 4, 3, 105),
    HARD("Hard", 5, 4, 150)
}

data class GymPlan(val level: GymLevel, val minutes: Int, val strength: Boolean) {
    // Build only from names in the offline library. Calendar exceptions stay in Book.dates.
    fun week(): List<Routine> {
        val rest = level.rest + if (strength) 30 else 0
        val reps = if (strength) 6 else 10
        val setSeconds = 15 + reps * 4 + rest
        val count = ((minutes * 60 + rest) / (level.sets * setSeconds)).coerceIn(2, 6)
        fun session(title: String, vararg names: String): Routine {
            val moves = names.take(count).mapIndexed { i, name ->
                Target(name, level.sets, if (i < 3) reps else 12)
            }
            return Routine(title, moves, rest)
        }
        val off = Routine(rest = rest)
        val beginner = level == GymLevel.BEGINNER
        val press = if (beginner) "Dumbbell bench press" else "Bench press"
        val squat = if (beginner) "Goblet squat" else "Squat"
        val hinge = if (beginner) "Dumbbell deadlift" else "Romanian deadlift"
        val upper = session("Upper body", press, "Seated row", "Shoulder press", "Lat pulldown", "Hammer curl", "Triceps pushdown")
        val lower = session("Lower body", squat, hinge, "Leg press", "Leg curl", "Calf raise", "Dead bug")
        val legs = session("Legs & core", "Leg press", "Hip thrust", "Walking lunge", "Leg extension", "Calf raise", "Crunch")
        return when (level.sessions) {
            3 -> listOf(
                session("Full body A", squat, press, "Seated row", "Leg curl", "Lateral raise", "Dead bug"), off,
                session("Full body B", hinge, "Lat pulldown", "Shoulder press", "Step-up", "Hammer curl", "Bird dog"), off,
                session("Full body C", "Leg press", "Incline press", "Dumbbell row", "Calf raise", "Triceps pushdown", "Crunch"), off, off
            )
            4 -> listOf(upper, lower, off,
                session("Chest & back", "Incline press", "Lat pulldown", "Dumbbell row", "Dumbbell fly", "Face pull", "Biceps curl"),
                legs, off, off)
            else -> listOf(
                session("Push", press, "Shoulder press", "Incline press", "Lateral raise", "Triceps pushdown", "Dumbbell fly"),
                session("Pull", "Lat pulldown", "Barbell row", "Face pull", "Hammer curl", "Rear delt fly", "Cable curl"),
                lower, off, upper, legs, off
            )
        }
    }
}

// A shorter continuous effort replaces excess work with recovery, preserving each round's length.
fun RunRecipe.withEffortLimit(seconds: Int): RunRecipe {
    if (seconds <= 0) return this
    val limited = phases.groupBy { it.round }.flatMap { (round, steps) ->
        val walk = steps.filter { it.movement == RunMovement.WALK }.sumOf { it.seconds }
        val work = steps.sumOf { it.seconds } - walk
        if (work <= seconds) steps else buildList {
            val fast = steps.filter { it.movement == RunMovement.RUN }.sumOf { it.seconds } * seconds / work
            add(RunPhase(RunMovement.WALK, walk + work - seconds, round))
            add(RunPhase(RunMovement.JOG, seconds - fast, round))
            if (fast > 0) add(RunPhase(RunMovement.RUN, fast, round))
        }
    }
    return copy(phases = limited)
}

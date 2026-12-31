package dev.haider.setbook

import org.json.JSONObject

// The bundled illustrations work offline. Stable media IDs avoid matching unrelated exercise variants.
// GIFs: github.com/mohamedatef90/exercise-library. Photos: github.com/yuhonas/free-exercise-db.
internal data class ExerciseMedia(val illustration: String, val gif: String?, val photo: String?)

internal val exerciseMedia = mapOf(
    "Bench press" to ExerciseMedia("bench", "EIeI8Vf", "Barbell_Bench_Press_-_Medium_Grip"),
    "Incline barbell press" to ExerciseMedia("incline", "3TZduzM", "Barbell_Incline_Bench_Press_-_Medium_Grip"),
    "Close grip press" to ExerciseMedia("bench", "J6Dx1Mu", "Close-Grip_Barbell_Bench_Press"),
    "Incline press" to ExerciseMedia("incline", "ns0SIbU", "Incline_Dumbbell_Press"),
    "Dumbbell bench press" to ExerciseMedia("bench", "SpYC0Kp", "Dumbbell_Bench_Press"),
    "Dumbbell fly" to ExerciseMedia("fly", "yz9nUhF", "Dumbbell_Flyes"),
    "Floor press" to ExerciseMedia("floor", null, "Dumbbell_Floor_Press"),
    "Push-up" to ExerciseMedia("push", "I4hDWkc", "Pushups"),
    "Incline push-up" to ExerciseMedia("push_incline", null, "Incline_Push-Up"),
    "Dips" to ExerciseMedia("dip", "9WTm7dq", "Dips_-_Chest_Version"),
    "Lat pulldown" to ExerciseMedia("pulldown", "RVwzP10", "Wide-Grip_Lat_Pulldown"),
    "Seated row" to ExerciseMedia("row", "fUBheHs", "Seated_Cable_Rows"),
    "Straight arm pulldown" to ExerciseMedia("pull", "x69MAlq", "Straight-Arm_Pulldown"),
    "Face pull" to ExerciseMedia("face", "ZfyAGhK", "Face_Pull"),
    "Barbell row" to ExerciseMedia("bent_row", "eZyBC3j", "Bent_Over_Barbell_Row"),
    "Pendlay row" to ExerciseMedia("pendlay", null, null),
    "Deadlift" to ExerciseMedia("hinge", "ila4NZS", "Barbell_Deadlift"),
    "Dumbbell row" to ExerciseMedia("bent_row", "C0MA9bC", "One-Arm_Dumbbell_Row"),
    "Chest supported row" to ExerciseMedia("supported", "7vG5o25", null),
    "Shrug" to ExerciseMedia("shrug", "NJzBsGJ", "Dumbbell_Shrug"),
    "Pull-up" to ExerciseMedia("chin", "lBDjFxJ", "Pullups"),
    "Chin-up" to ExerciseMedia("chin", "T2mxWqc", "Chin-Up"),
    "Inverted row" to ExerciseMedia("inverted", null, "Inverted_Row"),
    "Lateral raise" to ExerciseMedia("lateral", "DsgkuIt", "Side_Lateral_Raise"),
    "Shoulder press" to ExerciseMedia("press", "A6wtbuL", "Dumbbell_Shoulder_Press"),
    "Rear delt fly" to ExerciseMedia("reverse", "EAs3xL9", "Seated_Bent-Over_Rear_Delt_Raise"),
    "Front raise" to ExerciseMedia("raise", "3eGE2JC", "Front_Two-Dumbbell_Raise"),
    "Arnold press" to ExerciseMedia("press", "Xy4jlWA", "Arnold_Dumbbell_Press"),
    "Overhead press" to ExerciseMedia("press", "Kyd9Rz5", "Standing_Military_Press"),
    "Landmine press" to ExerciseMedia("landmine", null, "Landmine_Linear_Jammer"),
    "Biceps curl" to ExerciseMedia("curl", "3s4NnTh", "Dumbbell_Bicep_Curl"),
    "Hammer curl" to ExerciseMedia("curl", "slDvUAU", "Hammer_Curls"),
    "Concentration curl" to ExerciseMedia("seated_curl", "gvsWLQw", "Concentration_Curls"),
    "Triceps extension" to ExerciseMedia("extend", "PdmaD0N", "Seated_Triceps_Press"),
    "Triceps kickback" to ExerciseMedia("kickback", "W6PxUkg", "Tricep_Dumbbell_Kickback"),
    "Triceps pushdown" to ExerciseMedia("pushdown", "3ZflifB", "Triceps_Pushdown"),
    "Rope pushdown" to ExerciseMedia("pushdown", "dU605di", "Triceps_Pushdown_-_Rope_Attachment"),
    "Cable curl" to ExerciseMedia("curl", "G08RZcQ", "Standing_Biceps_Cable_Curl"),
    "Squat" to ExerciseMedia("squat", "iYzB0Cz", "Barbell_Squat"),
    "Front squat" to ExerciseMedia("front", "zG0zs85", "Front_Barbell_Squat"),
    "Romanian deadlift" to ExerciseMedia("romanian", null, "Romanian_Deadlift"),
    "Hip thrust" to ExerciseMedia("bridge", null, "Barbell_Hip_Thrust"),
    "Reverse lunge" to ExerciseMedia("lunge", "VaP75jl", null),
    "Goblet squat" to ExerciseMedia("front", "yn8yg1r", "Goblet_Squat"),
    "Walking lunge" to ExerciseMedia("lunge", "IZVHb27", "Dumbbell_Lunges"),
    "Bulgarian split squat" to ExerciseMedia("split", null, "Split_Squat_with_Dumbbells"),
    "Step-up" to ExerciseMedia("step", "aXtJhlg", "Dumbbell_Step_Ups"),
    "Dumbbell deadlift" to ExerciseMedia("romanian", "5eLRITT", null),
    "Leg press" to ExerciseMedia("leg_press", "yn2lLSI", "Leg_Press"),
    "Leg curl" to ExerciseMedia("leg_curl", null, "Lying_Leg_Curls"),
    "Leg extension" to ExerciseMedia("leg_extend", null, "Leg_Extensions"),
    "Calf raise" to ExerciseMedia("calf", "ykUOVze", "Standing_Calf_Raises"),
    "Hack squat" to ExerciseMedia("squat", "Qa55kX1", "Narrow_Stance_Hack_Squats"),
    "Hip abduction" to ExerciseMedia("abduct", null, "Thigh_Abductor"),
    "Dead bug" to ExerciseMedia("dead_bug", "iny3m5y", null),
    "Crunch" to ExerciseMedia("crunch", "TFqbd8t", "Crunches"),
    "Reverse crunch" to ExerciseMedia("reverse_crunch", "nCU1Ekp", "Reverse_Crunch"),
    "Leg raise" to ExerciseMedia("leg_raise", "WhuFnR7", "Flat_Bench_Lying_Leg_Raise"),
    "Bird dog" to ExerciseMedia("bird", null, null),
    "Mountain climber" to ExerciseMedia("climb", "RJgzwny", null),
    "Bicycle crunch" to ExerciseMedia("bike", null, "Air_Bike")
)

internal fun JSONObject.onlineExercise(): Exercise {
    fun list(key: String, separator: String = ", "): String {
        val array = optJSONArray(key) ?: return ""
        return List(array.length()) { array.optString(it) }.joinToString(separator)
    }
    val gif = getString("gif").removeSuffix(".gif")
    require(gif.matches(Regex("[A-Za-z0-9_-]{1,64}")))
    return Exercise(getString("name"), list("targetMuscles"), list("equipment"), list("instructions", "\n\n"),
        "Online", list("secondaryMuscles"), gif)
}

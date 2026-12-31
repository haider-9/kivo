package dev.haider.setbook

// Local cues remain available without a connection or a third-party catalogue.
val library=buildList {
    fun addGroup(group:String,equipment:String,secondary:String,level:String="Beginner", rows:String) {
        rows.trimIndent().lines().filter(String::isNotBlank).forEach {
            add(Exercise(it.substringBefore('|'),group,equipment,it.substringAfter('|'),level,secondary))
        }
    }
    addGroup("Chest","Barbell","Triceps, shoulders","Intermediate","""
        Bench press|Plant your feet and set the safety arms. Lower the bar toward mid-chest. Press up without bouncing.
        Incline barbell press|Set a low incline and brace your feet. Lower to your upper chest. Press back over the shoulders.
        Close grip press|Use a shoulder-width grip. Keep wrists over elbows. Press up under control.
    """)
    addGroup("Chest","Dumbbell","Triceps, shoulders",rows="""
        Incline press|Set the bench to a low incline. Lower the weights beside the upper chest. Press up together.
        Dumbbell bench press|Brace against a flat bench. Lower both weights with elbows slightly tucked. Press smoothly.
        Dumbbell fly|Keep elbows softly bent. Open your arms within a comfortable range. Bring the weights together.
        Floor press|Lie on the floor with knees bent. Touch upper arms gently to the floor. Press vertically.
    """)
    addGroup("Chest","Bodyweight","Triceps, core",rows="""
        Push-up|Form a straight line from shoulders to heels. Lower your chest. Push the floor away.
        Incline push-up|Place hands on a stable raised surface. Keep hips in line. Lower and press back up.
        Dips|Support yourself on parallel bars. Lower through a comfortable range. Press back up without swinging.
    """)
    addGroup("Back","Cable","Biceps, rear delts",rows="""
        Lat pulldown|Secure thighs under the pad. Pull elbows down toward your sides. Return slowly.
        Seated row|Sit tall with a neutral spine. Draw the handle toward the lower ribs. Reach forward under control.
        Straight arm pulldown|Hinge slightly with soft elbows. Sweep the bar toward your thighs. Return slowly.
        Face pull|Use a high rope attachment. Pull toward your face while separating the rope ends. Ease forward.
    """)
    addGroup("Back","Barbell","Biceps, core","Intermediate","""
        Barbell row|Brace and hinge at the hips. Row to your lower ribs. Lower without rocking.
        Pendlay row|Hinge and brace over the bar. Row toward the torso. Reset on the floor after every rep.
        Deadlift|Start with the bar over midfoot. Brace and push the floor away. Keep the bar close and hinge to lower.
    """)
    addGroup("Back","Dumbbell","Biceps, core",rows="""
        Dumbbell row|Support one hand on a bench. Draw the opposite elbow to your hip. Lower slowly and switch sides.
        Chest supported row|Lie against an incline bench. Pull both elbows back. Lower fully without lifting the chest.
        Shrug|Hold weights at your sides. Lift shoulders straight up. Pause and lower without rolling them.
    """)
    addGroup("Back","Bodyweight","Biceps, core","Intermediate","""
        Pull-up|Take an overhand grip. Draw elbows toward your sides. Lower smoothly without swinging.
        Chin-up|Take an underhand grip. Pull your chest up toward the bar. Lower under control.
        Inverted row|Grip a fixed low bar. Keep the body straight. Pull the chest up and lower slowly.
    """)
    addGroup("Shoulders","Dumbbell","Triceps, upper back",rows="""
        Lateral raise|Start with weights at your sides. Raise out to shoulder height with soft elbows. Lower slowly.
        Shoulder press|Brace your trunk. Press from shoulder height overhead. Lower until elbows are comfortably bent.
        Rear delt fly|Hinge forward with a steady torso. Raise arms out to your sides. Lower under control.
        Front raise|Stand tall. Raise a weight in front to shoulder height. Lower without swinging.
        Arnold press|Start palms inward at shoulder level. Rotate gently as you press overhead. Reverse slowly.
    """)
    addGroup("Shoulders","Barbell","Triceps, core","Intermediate","""
        Overhead press|Brace your core and keep ribs down. Press the bar overhead. Return to shoulder height.
        Landmine press|Use a secure landmine setup. Press the free end up and forward. Return to your shoulder.
    """)
    addGroup("Arms","Dumbbell","Forearms",rows="""
        Biceps curl|Keep elbows by your sides. Curl the weights up. Lower without rocking.
        Hammer curl|Keep palms facing inward. Bend elbows to lift the weights. Lower fully.
        Concentration curl|Brace your upper arm against your thigh. Curl slowly. Lower and repeat on both sides.
        Triceps extension|Support a weight overhead. Bend elbows to lower it behind the head. Extend smoothly.
        Triceps kickback|Hinge forward and keep upper arms still. Straighten elbows. Bend them slowly.
    """)
    addGroup("Arms","Cable","Forearms",rows="""
        Triceps pushdown|Tuck elbows against your sides. Press the handle down. Return without moving upper arms.
        Rope pushdown|Keep elbows close. Extend and separate the rope ends slightly. Return under control.
        Cable curl|Use a low pulley. Keep upper arms steady. Curl up and lower slowly.
    """)
    addGroup("Legs","Barbell","Glutes, core","Intermediate","""
        Squat|Set safety arms and brace. Bend knees and hips together. Push through your full foot to stand.
        Front squat|Rest the bar on the front shoulders. Keep elbows high as you squat. Drive back to standing.
        Romanian deadlift|Soften knees and push hips back. Keep the bar close. Stand as the hips move forward.
        Hip thrust|Brace upper back against a stable bench. Drive hips up with ribs down. Lower slowly.
        Reverse lunge|Step back with one foot. Lower under control. Push through the front foot to stand.
    """)
    addGroup("Legs","Dumbbell","Glutes, core",rows="""
        Goblet squat|Hold a weight close to the chest. Sit between your hips. Press through your feet to stand.
        Walking lunge|Step forward and bend both knees. Push through the lead foot. Alternate legs.
        Bulgarian split squat|Rest one foot on a low bench behind you. Lower on the front leg. Stand and repeat on each side.
        Step-up|Place one foot on a stable step. Stand using the elevated leg. Step down slowly and switch.
        Dumbbell deadlift|Hold weights close to your legs. Bend at hips and knees. Push the floor away to stand.
    """)
    addGroup("Legs","Machine","Glutes",rows="""
        Leg press|Set feet securely on the platform. Lower while keeping hips on the pad. Press without snapping knees straight.
        Leg curl|Align your knees with the pivot. Bend knees against the pad. Return slowly.
        Leg extension|Align knees with the pivot. Straighten your legs. Pause and lower under control.
        Calf raise|Lower heels through a comfortable range. Rise onto the balls of your feet. Pause and lower.
        Hack squat|Keep back against the pad. Bend knees and hips. Press through your feet.
        Hip abduction|Sit upright against the pad. Press knees apart. Bring them back slowly.
    """)
    addGroup("Core","Bodyweight","Hip flexors",rows="""
        Dead bug|Lie on your back with knees raised. Extend opposite arm and leg without arching. Switch sides.
        Crunch|Bend knees and relax your neck. Curl shoulder blades off the floor. Lower slowly.
        Reverse crunch|Bring bent knees toward your chest. Curl the pelvis slightly up. Unroll under control.
        Leg raise|Lie flat and brace your trunk. Raise legs together. Lower only as far as you can keep the back steady.
        Bird dog|Start on hands and knees. Extend opposite arm and leg. Pause, return and switch.
        Mountain climber|Start in a high plank. Bring one knee forward at a time. Keep hips steady.
        Bicycle crunch|Rotate the rib cage toward the opposite knee. Extend the other leg. Alternate slowly.
    """)
}

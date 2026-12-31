package dev.haider.setbook

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.Locale
import kotlin.math.*

import android.graphics.Path as NativePath
import android.graphics.Region
import android.graphics.Paint
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.graphics.PathParser

// One half of each silhouette, reflected about the spine. Coordinates use a
// 200 × 420 view box. The same contours drive painting and touch hit testing.
private data class Muscle(val name:String,val path:NativePath) {
    val hit = Region().apply { setPath(path,Region(-2,-2,202,422)) }
}
private fun drawing(back:Boolean):List<Muscle> = buildList {
    fun shape(name:String,d:String) {
        val half=PathParser.createPathFromPathData(d)!!
        add(Muscle(name,half))
        add(Muscle(name,NativePath(half).apply {transform(android.graphics.Matrix().apply {setScale(-1f,1f,100f,0f)})}))
    }
    shape("", "M100 6 Q78 6 79 30 Q80 43 88 51 L87 62 L57 74 Q44 80 42 100 L29 151 Q17 176 14 205 L7 226 Q9 243 17 241 L27 221 L27 205 Q42 182 44 157 Q57 145 62 118 L70 146 Q75 167 65 199 Q53 230 69 298 Q61 321 76 365 L75 389 L65 405 Q69 412 95 409 L94 385 Q89 358 93 334 L87 299 L96 256 L100 231Z")
    shape("Shoulders","M54 77 Q39 87 44 113 L60 104 Q62 88 79 76 Q67 70 54 77Z")
    shape("Arms", if(back)"M43 116 L60 107 Q59 132 48 146 L39 150 L36 142Z" else "M44 116 L60 108 Q60 130 47 145 Q34 151 38 135Z")
    shape("Arms","M34 149 Q20 168 17 202 L25 204 Q40 177 43 153 L37 159Z")
    if(back) {
        shape("Back","M90 56 L98 59 L98 125 L82 99 L67 86 L84 76Z")
        shape("Back","M63 92 Q81 97 96 132 L95 159 L77 151 Q63 125 63 92Z")
        shape("Back","M77 155 L94 165 L97 199 L74 185Z")
        shape("Legs","M72 188 Q94 196 98 209 L97 229 Q78 242 63 220 Q62 202 72 188Z")
        shape("Legs","M64 231 L82 240 L75 291 Q62 263 64 231Z M85 240 L96 234 Q92 265 83 293 L78 289Z")
    } else {
        shape("Chest","M65 98 Q73 77 98 81 L98 116 Q81 126 63 111Z")
        shape("Core","M68 120 L81 125 L82 178 L76 184 Q78 157 68 120Z")
        repeat(4){i->
            val y=124+18*i
            shape("Core","M85 $y L98 $y V${y+15} L85 ${y+14}Z")
        }
        shape("Legs","M68 194 L94 216 L81 265 Q69 240 68 194Z M64 210 Q56 240 73 289 L79 277 Q67 248 64 210Z M94 236 L85 293 Q76 281 84 264Z")
    }
    shape("Legs",if(back)"M73 305 Q62 337 82 358 L81 319Z M84 306 Q99 331 85 353Z" else "M72 306 Q66 319 78 356 L81 320Z M84 308 Q96 331 85 367Z")
}

@Composable fun MuscleMap(selected:String,choose:(String)->Unit) {
    var back by rememberSaveable {mutableStateOf(false)}
    val muscles=remember(back){drawing(back)}
    val active=colors.primary
    val inactive=colors.onSurface.copy(.32f)
    val skin=colors.onSurface.copy(.09f)
    val paint=remember {Paint(Paint.ANTI_ALIAS_FLAG)}
    Panel {
        Across {
            Title(if(selected=="Muscles") "Muscle map" else selected)
            TextButton({back=!back}){Text(if(back)"Show front" else "Show back")}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Canvas(Modifier.weight(1f).height(286.dp).pointerInput(back) {
                detectTapGestures {pt->
                    val scale=min(size.width/200f,size.height/420f)
                    val x=((pt.x-size.width/2)/scale+100).roundToInt()
                    val y=((pt.y-size.height/2)/scale+210).roundToInt()
                    muscles.lastOrNull { it.name.isNotEmpty() && it.hit.contains(x,y) }?.let { choose(it.name) }
                }
            }) {
                val scale=min(size.width/200f,size.height/420f)
                val canvas=drawContext.canvas.nativeCanvas
                canvas.save()
                canvas.translate(size.width/2-100*scale,size.height/2-210*scale)
                canvas.scale(scale,scale)
                muscles.forEach {m->
                    paint.color=when(m.name){""->skin;selected->active;else->inactive}.toArgb()
                    canvas.drawPath(m.path,paint)
                }
                canvas.restore()
            }
            Column {
                listOf("Shoulders",if(back)"Back" else "Chest","Arms",if(back)"Back" else "Core","Legs").distinct().forEach {name->
                    FilterChip(selected==name,{choose(name)},{Text(name)},shape=CircleShape)
                }
            }
        }
        Hint("Select a muscle group to filter exercises.")
    }
}

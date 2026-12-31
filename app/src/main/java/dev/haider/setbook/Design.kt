package dev.haider.setbook
import androidx.compose.material.icons.automirrored.rounded.ArrowBack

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

val colors @Composable get()=MaterialTheme.colorScheme
val unitPrefs=staticCompositionLocalOf { Prefs() }
val prefs @Composable get()=unitPrefs.current
val accents=listOf(Color(0xFFE1B8FA),Color(0xFF95DED2),Color(0xFFFFB99E),Color(0xFFBBC8FF))
val accentNames=listOf("Lilac","Mint","Peach","Iris")
@Composable fun CookieTheme(p:Prefs,content:@Composable ()->Unit) {
    val tint=accents[p.accent.coerceIn(accents.indices)]
    fun shade(base:Long,amt:Float)=lerp(Color(base),tint,amt)
    val scheme=if(p.light) lightColorScheme(
        background=shade(0xFFFFFCFF,.10f), surface=shade(0xFFFFFCFF,.10f),surfaceContainer=shade(0xFFEEECEF,.22f),
        surfaceContainerHigh=shade(0xFFE3DFE5,.34f),primary=lerp(tint,Color.Black,.57f),onPrimary=Color.White,
        primaryContainer=shade(0xFFF1EAF6,.6f),onPrimaryContainer=Color(0xFF26192C),
        secondaryContainer=shade(0xFFE8E1EC,.5f),onSecondaryContainer=Color(0xFF241C2C),
        onSurface=Color(0xFF241D27),onBackground=Color(0xFF241D27),onSurfaceVariant=Color(0xFF615B65)
    ) else darkColorScheme(
        background=shade(0xFF0F0912,.045f),surface=shade(0xFF0F0912,.045f),surfaceContainer=shade(0xFF1E1422,.075f),
        surfaceContainerHigh=shade(0xFF291C30,.13f),primary=tint,onPrimary=Color(0xFF281432),
        primaryContainer=shade(0xFF27172C,.26f),onPrimaryContainer=Color.White,
        secondaryContainer=shade(0xFF291932,.23f),onSecondaryContainer=Color.White,
        onSurface=Color(0xFFF9F0FA),onBackground=Color(0xFFF9F0FA),onSurfaceVariant=Color(0xFFD1C1D4)
    )
    CompositionLocalProvider(unitPrefs provides p) { MaterialTheme(colorScheme=styledPalette(p,scheme),
        shapes=Shapes(small=RoundedCornerShape(16.dp),medium=RoundedCornerShape(22.dp),large=RoundedCornerShape(28.dp),extraLarge=RoundedCornerShape(36.dp)),
        content=content) }
}

// The silhouette changes independently of the rectangular tap target.
class Cookie(private val lobes:Int=12,private val amplitude:Float=1f):Shape {
    override fun createOutline(size:Size,layoutDirection:LayoutDirection,density:Density):Outline {
        val path=Path()
        for(i in 0..240) {
            val a=i*PI/120
            val radius=(1.0-amplitude*.038*(1.0-cos(lobes*a))).toFloat()
            val x=size.width*.5f*(1+radius*cos(a).toFloat())
            val y=size.height*.5f*(1+radius*sin(a).toFloat())
            if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.close()
        return Outline.Generic(path)
    }
}
@Composable fun Medallion(size:Int=48,selected:Boolean=true,lobes:Int=9,content:@Composable BoxScope.()->Unit) {
    val amount by animateFloatAsState(if(selected) 1f else 0f,spring(.65f,430f),label="Cookie")
    Box(Modifier.size(size.dp).background(if(selected) colors.primary else colors.surfaceContainerHigh,if(prefs.style=="Cookie")Cookie(lobes,amount) else controlShape),
        contentAlignment=Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides if(selected) colors.onPrimary else colors.onSurface) { content() }
    }
}
@Composable fun Glyph(icon:ImageVector,desc:String?=null,size:Int=23) = Icon(icon,desc,Modifier.size(size.dp))
@Composable fun Action(icon:ImageVector,desc:String,enabled:Boolean=true,onClick:()->Unit) {
    IconButton(onClick,enabled=enabled) { Glyph(icon,desc) }
}
@Composable fun Heading(text:String)=Text(if(prefs.style=="ZZZ")text.uppercase() else text,fontFamily=headlineFont,fontWeight=FontWeight.Bold,fontSize=32.sp,lineHeight=37.sp,letterSpacing=(-1).sp)
@Composable fun Title(text:String)=Text(text,fontFamily=headlineFont,fontWeight=FontWeight.Bold,fontSize=20.sp,lineHeight=25.sp,letterSpacing=(-.35).sp)
@Composable fun Hint(text:String,modifier:Modifier=Modifier)=Text(text,modifier,color=colors.onSurfaceVariant,fontSize=14.sp,lineHeight=20.sp)
@Composable fun Gap(n:Int=12)=Spacer(Modifier.height(n.dp))
@Composable fun Line()=HorizontalDivider(color=colors.onSurface.copy(alpha=.09f))
@Composable fun Panel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Column(modifier.fillMaxWidth().background(colors.surfaceContainer,groupShape).padding(18.dp),content=content)
}
@Composable fun Across(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween,content=content)
}
@Composable fun Primary(label:String,icon:ImageVector?=null,enabled:Boolean=true,onClick:()->Unit) {
    Button(onClick,Modifier.fillMaxWidth().heightIn(min=58.dp),shape=controlShape,enabled=enabled) {
        if(icon!=null) { Glyph(icon); Spacer(Modifier.width(10.dp)) }
        Text(label,fontSize=18.sp,fontWeight=FontWeight.Bold)
    }
}
@Composable fun Soft(label:String,enabled:Boolean=true,onClick:()->Unit) {
    FilledTonalButton(onClick,enabled=enabled,shape=controlShape,contentPadding=PaddingValues(horizontal=18.dp,vertical=10.dp),modifier=Modifier.heightIn(min=46.dp)) {
        Text(label,fontWeight=FontWeight.SemiBold)
    }
}
@Composable fun Top(label:String,onBack:()->Unit,actions:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Action(Icons.AutoMirrored.Rounded.ArrowBack,"Back",onClick=onBack)
        Text(label,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
        actions()
    }
}
@Composable fun ColumnScope.Page(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=22.dp),content=content)
}
@Composable fun Footer(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp),content=content)
}
@Composable fun Field(value:String,label:String,modifier:Modifier=Modifier,kind:KeyboardType=KeyboardType.Text,
                      multiline:Boolean=false,change:(String)->Unit) {
    OutlinedTextField(value,change,modifier.fillMaxWidth(),label={ Text(label) },singleLine=!multiline,
        minLines=if(multiline) 3 else 1,shape=RoundedCornerShape(18.dp),keyboardOptions=KeyboardOptions(keyboardType=kind),
        visualTransformation=if(kind==KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None)
}
@Composable fun Confirm(title:String,body:String,ok:String,close:()->Unit,accept:()->Unit) {
    AlertDialog(onDismissRequest=close,title={Title(title)},text={ Text(body) },
        confirmButton={ TextButton({ close(); accept() }) { Text(ok) } },
        dismissButton={ TextButton(close) { Text("Cancel") } })
}
@Composable fun Choices(items:List<String>,chosen:String,choose:(String)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items.forEach { label->FilterChip(chosen==label,{ choose(label) },{Text(label)},shape=controlShape) }
    }
}
@Composable fun DatePick(day:LocalDate,close:()->Unit,choose:(LocalDate)->Unit) {
    val ctx=LocalContext.current
    DisposableEffect(day) {
        val picker=android.app.DatePickerDialog(ctx,{ _,y,m,d->choose(LocalDate.of(y,m+1,d));close() },day.year,day.monthValue-1,day.dayOfMonth)
        picker.setOnCancelListener { close() }
        picker.show()
        onDispose { picker.dismiss() }
    }
}
@Composable fun NumberDialog(label:String,initial:String,min:Double,max:Double,decimal:Boolean=false,
                            close:()->Unit,apply:(Double)->Unit) {
    var raw by remember { mutableStateOf(initial) }
    val v=raw.replace(',','.').toDoubleOrNull()
    val valid=v!=null && v in min..max && (decimal || v%1.0==0.0)
    AlertDialog(onDismissRequest=close,title={Title(label)},text={
        Column {
            Field(raw,label,kind=if(decimal) KeyboardType.Decimal else KeyboardType.Number) {
                if(it.length<=8 && it.matches(Regex("[0-9]*([.,][0-9]{0,2})?"))) raw=it
            }
            if(!valid) Hint("Enter ${number(min)} to ${number(max)}")
        }
    },confirmButton={TextButton({apply(v!!);close()},enabled=valid){Text("Save")}},
        dismissButton={TextButton(close){Text("Cancel")}})
}
@Composable fun ItemRow(name:String,sub:String="",end:String="",click:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().then(if(click!=null) Modifier.clickable(onClick=click) else Modifier).padding(vertical=13.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            if(sub.isNotBlank()) Hint(sub)
        }
        if(end.isNotBlank()) Text(end,fontWeight=FontWeight.SemiBold,color=colors.primary)
        if(click!=null) Glyph(Icons.Rounded.ChevronRight)
    }
}

val styleNames=listOf("Cookie","Material","Editorial","ZZZ")
private fun styledPalette(p:Prefs,base:ColorScheme):ColorScheme {
    if (p.style=="Cookie") return base
    val paper=p.style=="Editorial"
    val industrial=p.style=="ZZZ"
    val bg=when {
        paper -> if(p.light) 0xFFFAF3E7 else 0xFF201D19
        industrial -> if(p.light) 0xFFF2F1EC else 0xFF101113
        else -> if(p.light) 0xFFF9F9FD else 0xFF17181C
    }
    val ink=if (p.light) Color(0xFF201F1D) else Color(0xFFF4F0E9)
    val accent=when {
        paper -> if(p.light) Color(0xFF9B3F25) else Color(0xFFEDAA85)
        industrial -> if(p.light) Color(0xFFB23210) else Color(0xFFFF683D)
        else -> base.primary
    }
    val surface=Color(bg)
    val layer=lerp(surface,ink,if(paper).04f else .08f)
    val selected=lerp(layer,accent,.27f)
    return base.copy(background=surface,surface=surface,surfaceContainer=layer,
        surfaceContainerLow=layer,surfaceContainerHigh=lerp(surface,ink,.13f),
        surfaceContainerHighest=lerp(surface,ink,.17f),surfaceVariant=layer,
        onBackground=ink,onSurface=ink,onSurfaceVariant=lerp(ink,surface,.21f),
        primary=accent,onPrimary=if(p.light) Color.White else Color(0xFF1C1411),
        primaryContainer=selected,onPrimaryContainer=ink,secondaryContainer=selected,
        onSecondaryContainer=ink,outline=lerp(surface,ink,.55f))
}
val groupShape:Shape @Composable get()=when(prefs.style) {
    "ZZZ" -> CutCornerShape(12.dp)
    "Editorial" -> RoundedCornerShape(5.dp)
    "Material" -> RoundedCornerShape(18.dp)
    else -> RoundedCornerShape(28.dp)
}
val controlShape:Shape @Composable get()=when(prefs.style) {
    "ZZZ" -> CutCornerShape(9.dp)
    "Editorial" -> RoundedCornerShape(5.dp)
    else -> CircleShape
}
val headlineFont @Composable get()=when(prefs.style) {
    "Editorial" -> androidx.compose.ui.text.font.FontFamily.Serif
    "ZZZ" -> androidx.compose.ui.text.font.FontFamily.Monospace
    else -> androidx.compose.ui.text.font.FontFamily.SansSerif
}
@Composable fun Countdown(seconds:Long) {
    val style=prefs.style
    when(style) {
        "Editorial" -> Box(Modifier.size(184.dp).border(1.dp,colors.primary,CircleShape),contentAlignment=Alignment.Center) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text("Rest",fontFamily=headlineFont,color=colors.primary,fontSize=19.sp)
                Text(clock(seconds),fontFamily=headlineFont,fontSize=41.sp,lineHeight=52.sp)
            }
        }
        "ZZZ" -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Text("REST",fontWeight=FontWeight.Black,color=colors.primary,letterSpacing=4.sp)
            Text(clock(seconds),fontSize=68.sp,fontWeight=FontWeight.Black,lineHeight=82.sp,
                fontStyle=androidx.compose.ui.text.font.FontStyle.Italic,letterSpacing=(-3).sp)
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                repeat(14) {Box(Modifier.size(10.dp,8.dp).background(colors.primary,CutCornerShape(2.dp)))}
            }
        }
        else -> Medallion(196,true,12) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text("Rest",fontSize=19.sp,fontWeight=FontWeight.Bold)
                Text(clock(seconds),fontSize=47.sp,lineHeight=54.sp,fontWeight=FontWeight.Black,letterSpacing=(-2).sp)
            }
        }
    }
}

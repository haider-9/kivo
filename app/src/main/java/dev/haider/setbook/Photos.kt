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

import android.content.Context
import android.net.Uri
import android.graphics.ImageDecoder
import android.graphics.Bitmap
import java.io.File
import java.util.UUID
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

val angles=listOf("Front","Side","Back")
internal fun decode(source:ImageDecoder.Source,limit:Int)=ImageDecoder.decodeBitmap(source) {decoder,info,_->
    val w=info.size.width
    val h=info.size.height
    val ratio=min(1.0,limit.toDouble()/max(w,h))
    decoder.setTargetSize(max(1,(w*ratio).roundToInt()),max(1,(h*ratio).roundToInt()))
    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
}
private fun storePhoto(context:Context,uri:Uri):String {
    return savePhoto(context,decode(ImageDecoder.createSource(context.contentResolver,uri),1600))
}
private fun savePhoto(context:Context,bitmap:Bitmap):String {
    val file=File(context.pictures(),"${UUID.randomUUID()}.jpg")
    try {
        file.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.JPEG,89,it))}
        return file.name
    } catch(e:Exception) {file.delete();throw e}
    finally {bitmap.recycle()}
}
@Composable fun Photo(file:String,modifier:Modifier=Modifier,large:Boolean=false,description:String="Progress photo") {
    val context=LocalContext.current
    val image by produceState<ImageBitmap?>(null,file,large) {
        value=null
        if(file.isNotEmpty()) value=withContext(Dispatchers.IO) {
            runCatching { decode(ImageDecoder.createSource(File(context.pictures(),file)),if(large)1080 else 360).asImageBitmap() }.getOrNull()
        }
    }
    val pic=image
    if(pic!=null) Image(pic,description,modifier,contentScale=if(large)ContentScale.Fit else ContentScale.Crop)
    else Box(modifier.background(colors.surfaceContainerHigh),contentAlignment=Alignment.Center) {
        Glyph(if(file.isEmpty())Icons.Rounded.AddAPhoto else Icons.Rounded.Image,description)
    }
}
private fun optional(raw:String,max:Double)=raw.isBlank() || (raw.replace(',','.').toDoubleOrNull()?.let {it>0.0 && it<=max}==true)
@Composable fun ColumnScope.CheckIn(vm:Coach,b:Book,day:LocalDate,close:()->Unit) {
    val c=LocalContext.current
    val p=b.prefs
    val existing=b.entries[day] ?: Entry(day)
    var weight by rememberSaveable {mutableStateOf(existing.kg?.let(p::display) ?: "")}
    var waist by rememberSaveable {mutableStateOf(existing.waist?.let(::number) ?: "")}
    var chest by rememberSaveable {mutableStateOf(existing.chest?.let(::number) ?: "")}
    var note by rememberSaveable {mutableStateOf(existing.note)}
    var pics by rememberSaveable {mutableStateOf(ArrayList(existing.pictures))}
    var selected by rememberSaveable {mutableIntStateOf(0)}
    var dialog by remember {mutableStateOf("")}
    var importing by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun removeUnused(keep:Collection<String>) {
        val unused=pics.filter {it!="" && it !in keep && it !in existing.pictures}
        unused.forEach { File(c.pictures(),it).delete() }
    }
    fun replace(name:String) {
        val new=pics.replace(selected,name)
        removeUnused(new)
        pics=ArrayList(new)
    }
    fun importPhoto(uri:Uri) {
        importing=true
        scope.launch {
            try {replace(withContext(Dispatchers.IO){storePhoto(c,uri)})}
            catch(e:Exception) {vm.message="Photo could not be loaded"}
            finally {importing=false}
        }
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {uri->if(uri!=null)importPhoto(uri)}
    var capture by remember {mutableStateOf(false)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if(it)capture=true else vm.message="Camera permission denied. You can still choose from your gallery."
    }
    if(capture) {
        val ref=remember(b.entries,day,selected) {b.entries.values.filter {
            it.day<day && it.pictures[selected].isNotEmpty()
        }.maxByOrNull {it.day}}
        PoseCamera(ref,selected,{capture=false}) { bitmap ->
            capture=false
            importing=true
            scope.launch {
                try { replace(withContext(Dispatchers.IO) {savePhoto(c,bitmap)}) }
                catch(e:Exception) {vm.message="Could not save the photo"}
                finally {importing=false}
            }
        }
        return
    }
    fun dismiss() {if(!importing) {removeUnused(emptyList());close()}}
    BackHandler {dismiss()}
    val hide={dialog=""}
    if(dialog=="delete") Confirm("Remove check-in?","This deletes the entry and its private photos from Kivo.","Delete",hide) {
        vm.change(b.copy(entries=b.entries-day));dismiss()
    }
    if(dialog=="photo") AlertDialog(onDismissRequest=hide,title={Title(angles[selected])},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(pics[selected].isNotBlank()) Photo(pics[selected],Modifier.fillMaxWidth().height(260.dp),true)
            TextButton({
                hide()
                if(c.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)
                    capture=true
                else permission.launch(android.Manifest.permission.CAMERA)
            }){Text("Take photo")}
            TextButton({ hide();gallery.launch("image/*") }){Text("Choose from gallery")}
            if(pics[selected].isNotBlank()) TextButton({replace("");hide()}){Text("Remove photo",color=colors.error)}
        }
    },confirmButton={TextButton(hide){Text("Close")}})
    Top(day.label(),{dismiss()}) { if(day in b.entries)Action(Icons.Rounded.DeleteOutline,"Delete entry",!importing){dialog="delete"} }
    val valid=p.hideBodyMetrics || (optional(weight,2500.0) && optional(waist,500.0) && optional(chest,500.0))
    Page {
        Gap();Heading("Check-in");Gap(18)
        if(!p.hideBodyMetrics) {
            Field(weight,"Body weight (${p.unit})",kind=KeyboardType.Decimal){weight=it.take(7)}
            Gap()
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Field(waist,"Waist (cm)",Modifier.weight(1f),KeyboardType.Decimal){waist=it.take(6)}
                Field(chest,"Chest (cm)",Modifier.weight(1f),KeyboardType.Decimal){chest=it.take(6)}
            }
            if(!valid) Text("Check your measurements. Use positive numbers or leave blank.",color=colors.error)
        }
        Gap(22)
        Across {Title("Progress photos");Glyph(Icons.Rounded.Lock,size=18)}
        Gap()
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            angles.forEachIndexed { i,label->
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Photo(pics[i],Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(20.dp)).clickable(!importing){selected=i;dialog="photo"},description=label)
                    Gap(5);Hint(label)
                }
            }
        }
        if(importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        Gap();Hint("Photos stay in Kivo. Originals you choose from your gallery remain there.")
        Gap();Field(note,"Notes",multiline=true){note=it.take(2000)}
    }
    Footer { Primary("Save check-in",enabled=valid && !importing && (pics.any {it.isNotBlank()} || listOf(weight,waist,chest,note).any {it.isNotBlank()})) {
        fun v(s:String)=s.replace(',','.').toDoubleOrNull()
        val kg=if(p.hideBodyMetrics) existing.kg else if(weight==existing.kg?.let(p::display))existing.kg else v(weight)?.let(p::toKg)
        val waistValue=if(p.hideBodyMetrics) existing.waist else v(waist)
        val chestValue=if(p.hideBodyMetrics) existing.chest else v(chest)
        vm.change(b.copy(entries=b.entries+(day to Entry(day,kg,waistValue,chestValue,note,pics.toList()))))
        close()
    } }
}

@Composable fun ColumnScope.Compare(b:Book,close:()->Unit) {
    var angle by rememberSaveable {mutableIntStateOf((0..2).maxBy { i->b.entries.values.count { it.pictures[i].isNotEmpty() } })}
    val entries=remember(b.entries,angle) {b.entries.values.filter {it.pictures[angle].isNotEmpty()}.sortedBy {it.day}}
    var left by remember(angle) {mutableIntStateOf(0)}
    var right by remember(angle) {mutableIntStateOf(entries.lastIndex)}
    var chooser by remember {mutableIntStateOf(0)}
    var mode by rememberSaveable {mutableStateOf("Slide")}
    var split by remember {mutableFloatStateOf(.5f)}
    var running by remember(angle,mode) {mutableStateOf(false)}
    var frame by remember(angle,mode) {mutableIntStateOf(0)}
    LaunchedEffect(running,angle) {while(running){ delay(900);frame=(frame+1)%entries.size }}
    if(chooser!=0) AlertDialog(onDismissRequest={chooser=0},title={Title("Select photo")},text={
        LazyColumn(Modifier.heightIn(max=340.dp)) {
            itemsIndexed(entries) {i,e->ItemRow(e.day.label("d MMM yyyy")) {
                if(chooser==1)left=i else right=i
                chooser=0
            }}
        }
    },confirmButton={TextButton({chooser=0}){Text("Cancel")}})
    Top("Compare photos",close)
    Page {
        Choices(angles,angles[angle]){angle=angles.indexOf(it)}
        if(entries.size<2) {
            Gap();Hint("Save two ${angles[angle].lowercase()} photos on different dates to compare.")
        } else {
            Choices(listOf("Slide","Side by side","Timelapse"),mode){mode=it}
            Gap()
            if(mode=="Timelapse") {
                Photo(entries[frame].pictures[angle],Modifier.fillMaxWidth().heightIn(max=410.dp).aspectRatio(.8f),true)
                Across {
                    Text(entries[frame].day.label("d MMM yyyy"))
                    Soft(if(running)"Pause" else "Play"){running=!running}
                }
                Slider(frame.toFloat(),{running=false;frame=it.roundToInt()},valueRange=0f..entries.lastIndex.toFloat())
                key(angle) { ExportMovie(entries,angle){ running=false } }
            } else {
                Across {
                    Soft(entries[left].day.label("d MMM yy")){chooser=1}
                    Soft(entries[right].day.label("d MMM yy")){chooser=2}
                }
                Gap()
                if(mode=="Slide") {
                    Box(Modifier.fillMaxWidth().heightIn(max=430.dp).aspectRatio(.8f).clip(RoundedCornerShape(22.dp))) {
                        Photo(entries[right].pictures[angle],Modifier.fillMaxSize(),true)
                        val cut=object:Shape {
                            override fun createOutline(size:Size,layoutDirection:LayoutDirection,density:Density)=
                                Outline.Rectangle(Rect(0f,0f,size.width*split,size.height))
                        }
                        Photo(entries[left].pictures[angle],Modifier.fillMaxSize().clip(cut).background(colors.background),true)
                        Canvas(Modifier.fillMaxSize()) {drawLine(Color.White,Offset(size.width*split,0f),Offset(size.width*split,size.height),2.dp.toPx())}
                    }
                    Slider(split,{split=it},modifier=Modifier.semantics {contentDescription="Photo split"})
                } else Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    listOf(left,right).forEach {Photo(entries[it].pictures[angle],Modifier.weight(1f).aspectRatio(.65f),true)}
                }
            }
        }
    }
}

@Composable private fun ExportMovie(entries:List<Entry>,angle:Int,stop:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var frames by rememberSaveable {mutableIntStateOf(10)}
    var count by remember {mutableIntStateOf(0)}
    var message by remember {mutableStateOf("")}
    var task by remember {mutableStateOf<Job?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) {uri->
        if(uri!=null) {
            count=0
            message=""
            task=scope.launch {
                try {
                    exportVideo(context,entries.map {it.pictures[angle]},uri,frames) { count=it }
                    message="Saved MP4 · ${entries.size} photos"
                } catch(e:CancellationException) {
                    message="Export cancelled"
                    throw e
                } catch(e:Exception) {
                    message="Export failed. Check storage and H.264 support."
                } finally {task=null}
            }
        }
    }
    Gap()
    if(task==null) {
        Hint("Time per photo")
        val rates=mapOf("0.3 sec" to 3,"1 sec" to 10,"2 sec" to 20)
        Choices(rates.keys.toList(),rates.entries.first {it.value==frames}.key) {frames=rates.getValue(it)}
        Hint("A silent MP4 will be saved outside Kivo. Choose a private folder.")
        Gap()
        Primary("Export ${angles[angle].lowercase()} video") {
            stop()
            picker.launch("Kivo-${angles[angle]}-${LocalDate.now()}.mp4")
        }
    } else {
        Hint("Encoding photo $count of ${entries.size}. Stay on this screen.")
        LinearProgressIndicator(progress={count.toFloat()/entries.size},modifier=Modifier.fillMaxWidth())
        TextButton({task?.cancel()}) {Text("Cancel export")}
    }
    if(message.isNotEmpty())Hint(message)
}

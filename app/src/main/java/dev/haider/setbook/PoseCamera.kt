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

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.view.TextureView
import android.os.Handler
import android.os.HandlerThread
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect

// Read only the native preview surface. Reference photos, alignment guides and
// countdown are sibling Compose layers and can never be baked into a capture.
@Suppress("DEPRECATION")
private class PreviewSession(
    private val view:TextureView,
    private val front:Boolean,
    private val onSize:(Int,Int)->Unit,
    private val onReady:()->Unit,
    private val onError:()->Unit
):TextureView.SurfaceTextureListener {
    private val worker=HandlerThread("Kivo camera").apply {start()}
    private val handler=Handler(worker.looper)
    private var camera:Camera?=null
    @Volatile private var stopped=false
    private var hasFrame=false
    fun start() {
        view.surfaceTextureListener=this
        view.surfaceTexture?.let { onSurfaceTextureAvailable(it,view.width,view.height) }
    }
    override fun onSurfaceTextureAvailable(surface:SurfaceTexture,width:Int,height:Int) {
        val rotation=(view.display?.rotation ?: 0)*90
        handler.post {
            if(stopped) return@post
            try {
                val info=Camera.CameraInfo()
                val facing=if(front) Camera.CameraInfo.CAMERA_FACING_FRONT else Camera.CameraInfo.CAMERA_FACING_BACK
                val id=(0 until Camera.getNumberOfCameras()).first { Camera.getCameraInfo(it,info);info.facing==facing }
                val degrees=if(front) (360-(info.orientation+rotation)%360)%360 else (info.orientation-rotation+360)%360
                val device=Camera.open(id)
                camera=device
                val params=device.parameters
                val size=params.supportedPreviewSizes.minBy {
                    abs(it.width-1440)+abs(it.height-1080)+abs(3*it.width-4*it.height)
                }
                params.setPreviewSize(size.width,size.height)
                if(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in params.supportedFocusModes.orEmpty())
                    params.focusMode=Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                device.parameters=params
                device.setDisplayOrientation(degrees)
                val rotated=degrees%180!=0
                view.post { if(!stopped) onSize(if(rotated)size.height else size.width, if(rotated)size.width else size.height) }
                if(stopped) {release();return@post}
                device.setPreviewTexture(surface)
                device.startPreview()
            } catch(e:Exception) {
                release()
                view.post {if(!stopped) onError()}
            }
        }
    }
    private fun release() {
        camera?.let { runCatching { it.stopPreview() };it.release() }
        camera=null
    }
    override fun onSurfaceTextureUpdated(surface:SurfaceTexture) {
        if(!hasFrame && !stopped) {hasFrame=true;onReady()}
    }
    override fun onSurfaceTextureSizeChanged(s:SurfaceTexture,w:Int,h:Int) = Unit
    override fun onSurfaceTextureDestroyed(s:SurfaceTexture):Boolean {
        handler.post {release()}
        return true
    }
    fun close() {
        stopped=true
        view.surfaceTextureListener=null
        handler.post { release();worker.quitSafely() }
    }
}

@Composable fun ColumnScope.PoseCamera(reference:Entry?,pose:Int,close:()->Unit,save:(Bitmap)->Unit) {
    val context=LocalContext.current
    var front by rememberSaveable {mutableStateOf(true)}
    val preview=remember(front){TextureView(context)}
    var ready by remember(front){mutableStateOf(false)}
    var error by remember(front){mutableStateOf(false)}
    var opacity by rememberSaveable {mutableFloatStateOf(.37f)}
    var delaySeconds by rememberSaveable {mutableIntStateOf(3)}
    var left by remember(front){mutableIntStateOf(-1)}
    var width by remember(front){mutableIntStateOf(720)}
    var height by remember(front){mutableIntStateOf(960)}
    BackHandler {close()}
    LifecycleResumeEffect(preview) {
        val session=PreviewSession(preview,front,{w,h->width=w;height=h},{ready=true},{error=true})
        error=false
        session.start()
        onPauseOrDispose { left=-1;ready=false;session.close() }
    }
    LaunchedEffect(left,ready) {
        if(!ready)return@LaunchedEffect
        if(left>0){delay(1000);left--}
        else if(left==0) {
            left=-1
            val frame=runCatching { preview.getBitmap(width,height) }.getOrNull()
            if(frame!=null)save(frame) else error=true
        }
    }
    Top("${angles[pose]} photo",close) {
        Action(Icons.Rounded.Cameraswitch,"Switch camera",left<0){front=!front}
    }
    Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black),contentAlignment=Alignment.Center) {
        Box(Modifier.aspectRatio(width.toFloat()/height).clipToBounds()) {
            key(preview) {AndroidView(factory={preview},modifier=Modifier.fillMaxSize())}
            if(reference!=null) Photo(reference.pictures[pose],Modifier.fillMaxSize().alpha(opacity),true)
            Canvas(Modifier.fillMaxSize()) {
                val ink=Color.White.copy(.42f)
                for (ratio in listOf(.25f,.5f,.75f)) drawLine(ink,Offset(size.width*ratio,0f),Offset(size.width*ratio,size.height))
                for (ratio in listOf(.12f,.5f,.88f)) drawLine(ink,Offset(0f,size.height*ratio),Offset(size.width,size.height*ratio))
            }
        }
        if(left>0)Text(left.toString(),fontSize=72.sp,color=Color.White,fontWeight=FontWeight.Bold)
        if(error) Text("Camera unavailable. Try switching cameras or use the gallery.",Modifier.background(Color.Black).padding(20.dp),color=Color.White)
    }
    Footer {
        if(reference!=null) {
            Hint("Reference · ${reference.day.label()} · ${(100*opacity).roundToInt()}%")
            Slider(opacity,{opacity=it},valueRange=0f..0.85f)
        } else Hint("Line up with the guides. Your next photo can use this one as an overlay.")
        Choices(listOf("Now","3 sec","10 sec"),if(delaySeconds==0)"Now" else "$delaySeconds sec"){
            delaySeconds=it.substringBefore(' ').toIntOrNull() ?: 0
        }
        Primary(if(left<0)"Take photo" else "Cancel countdown",enabled=ready && !error) {
            left=if(left<0)delaySeconds else -1
        }
    }
}

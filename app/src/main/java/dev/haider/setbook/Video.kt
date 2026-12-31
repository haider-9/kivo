package dev.haider.setbook

import android.content.Context
import android.graphics.*
import android.media.*
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.min

// Use the codec's actual plane strides. Only the current still and one YUV frame
// are retained, regardless of the number of progress photos.
private const val W=720
private const val H=960
private const val FPS=10

private class Frame {
    private val pixels=IntArray(W*H)
    private val planes=arrayOf(ByteArray(W*H),ByteArray(W*H/4),ByteArray(W*H/4))
    fun render(source:File) {
        val photo=decode(ImageDecoder.createSource(source),1280)
        val frame=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888)
        try {
            val scale=min(W.toFloat()/photo.width,H.toFloat()/photo.height)
            val x=(W-photo.width*scale)/2
            val y=(H-photo.height*scale)/2
            Canvas(frame).apply {
                drawColor(Color.BLACK)
                drawBitmap(photo,null,RectF(x,y,W-x,H-y),Paint(Paint.FILTER_BITMAP_FLAG))
            }
            frame.getPixels(pixels,0,W,0,0,W,H)
        } finally {photo.recycle();frame.recycle()}
        for(y in 0 until H) for(x in 0 until W) {
            val i=y*W+x
            val rgb=pixels[i]
            val r=rgb shr 16 and 255
            val g=rgb shr 8 and 255
            val b=rgb and 255
            planes[0][i]=(16+((66*r+129*g+25*b+128) shr 8)).toByte()
            if((x or y) and 1 == 0) {
                val j=(y/2)*(W/2)+x/2
                planes[1][j]=(128+((-38*r-74*g+112*b+128) shr 8)).toByte()
                planes[2][j]=(128+((112*r-94*g-18*b+128) shr 8)).toByte()
            }
        }
    }
    fun put(image:Image) {
        image.planes.forEachIndexed { i,plane ->
            val buf=plane.buffer
            val start=buf.position()
            val width=if(i==0) W else W/2
            val height=if(i==0) H else H/2
            val bytes=planes[i]
            val step=plane.pixelStride
            for(y in 0 until height) {
                val row=start+y*plane.rowStride
                if(step==1) {
                    buf.position(row)
                    buf.put(bytes,y*width,width)
                } else {
                    for(x in 0 until width) buf.put(row+x*step,bytes[y*width+x])
                }
            }
        }
    }
}

internal suspend fun exportVideo(context:Context,files:List<String>,destination:Uri,framesPerPhoto:Int,
                                 progress:(Int)->Unit) = withContext(Dispatchers.IO) {
    require(files.size>=2 && framesPerPhoto in 1..30)
    val temp=File.createTempFile("sequence",".mp4",context.cacheDir)
    try {
        encode(context.pictures(),files,temp,framesPerPhoto,progress)
        ensureActive()
        requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use { output ->
            temp.inputStream().use { it.copyTo(output) }
        }
    } finally {temp.delete()}
}
private suspend fun encode(folder:File,files:List<String>,target:File,repeats:Int,progress:(Int)->Unit) {
    val spec=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,W,H).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_BIT_RATE,3_000_000)
        setInteger(MediaFormat.KEY_FRAME_RATE,FPS)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1)
    }
    val codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    try {
        codec.configure(spec,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val mux=MediaMuxer(target.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val info=MediaCodec.BufferInfo()
            val frame=Frame()
            var track=-1
            var sent=0
            var eof=false
            var last=SystemClock.elapsedRealtime()
            while(true) {
                currentCoroutineContext().ensureActive()
                check(SystemClock.elapsedRealtime()-last<30000)
                val input=if(eof) -1 else codec.dequeueInputBuffer(5000)
                if(input>=0) {
                    val pts=sent*1_000_000L/FPS
                    if(sent==files.size*repeats) {
                        eof=true
                        codec.queueInputBuffer(input,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        val index=sent/repeats
                        if(sent%repeats==0) {
                            frame.render(File(folder,files[index]))
                            progress(index+1)
                        }
                        val image=requireNotNull(codec.getInputImage(input))
                        frame.put(image)
                        codec.queueInputBuffer(input,0,W*H*3/2,pts,0)
                        sent++
                    }
                    last=SystemClock.elapsedRealtime()
                }
                val out=codec.dequeueOutputBuffer(info,if(eof)10000 else 1000)
                if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track=mux.addTrack(codec.outputFormat)
                    mux.start()
                } else if(out>=0) {
                    if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                        mux.writeSampleData(track,requireNotNull(codec.getOutputBuffer(out)),info)
                    }
                    codec.releaseOutputBuffer(out,false)
                    last=SystemClock.elapsedRealtime()
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)break
                }
            }
            mux.stop()
        } finally {mux.release()}
    } finally {codec.release()}
}

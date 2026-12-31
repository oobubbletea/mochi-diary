package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

// Fixed frame intervals avoid screen recorder frame drops on slow emulators.
// Render the app's canvas directly, without recording any real journal entries.
internal fun renderSaveSample(file:File) {
    val art=SaveArtist()
    renderCanvasMovie(file,512,512,30,150) { canvas,i ->
        val night=i>=68
        val time=(if(night)i-68 else i)/30f
        val finish=(time-if(night).9f else .66f).coerceAtLeast(0f)
        canvas.drawColor(0xffeff0f2.toInt())
        canvas.save()
        if(!night)canvas.scale(.811f,.811f,256f,256f)
        art.paint(canvas,512f,512f,time,finish,night)
        canvas.restore()
    }
}

internal fun renderCanvasMovie(file:File,width:Int,height:Int,fps:Int,frames:Int,draw:(Canvas,Int)->Unit) {
    val format=MediaFormat.createVideoFormat("video/avc",width,height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_BIT_RATE,1900000)
        setInteger(MediaFormat.KEY_FRAME_RATE,fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1)
    }
    val codec=MediaCodec.createEncoderByType("video/avc")
    val mux=MediaMuxer(file.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val pixels=IntArray(width*height)
    var track=-1
    try {
        codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info=MediaCodec.BufferInfo()
        var i=0
        var ended=false
        val until=android.os.SystemClock.elapsedRealtime()+200000L
        while(!ended){
            check(android.os.SystemClock.elapsedRealtime()<until)
            val input=if(i<=frames)codec.dequeueInputBuffer(10000) else -1
            if(input>=0) {
                val us=i*1000000L/fps
                if(i==frames) codec.queueInputBuffer(input,0,0,us,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                else {
                    draw(canvas,i)
                    bitmap.getPixels(pixels,0,width,0,0,width,height)
                    val img=checkNotNull(codec.getInputImage(input))
                    val planes=img.planes
                    val y=planes[0].buffer
                    val u=planes[1].buffer
                    val v=planes[2].buffer
                    val ys=planes[0].rowStride
                    val cs=planes[1].rowStride
                    val cp=planes[1].pixelStride
                    for(row in 0 until height)for(col in 0 until width) {
                        val p=pixels[row*width+col]
                        val r=p shr 16 and 255
                        val g=p shr 8 and 255
                        val b=p and 255
                        y.put(row*ys+col,(((66*r+129*g+25*b+128) shr 8)+16).toByte())
                        if((row or col) and 1==0) {
                            val j=row/2*cs+col/2*cp
                            u.put(j,(((-38*r-74*g+112*b+128) shr 8)+128).toByte())
                            v.put(j,(((112*r-94*g-18*b+128) shr 8)+128).toByte())
                        }
                    }
                    codec.queueInputBuffer(input,0,width*height*3/2,us,0)
                }
                i++
            }
            val output=codec.dequeueOutputBuffer(info,10000L)
            if(output==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                track=mux.addTrack(codec.outputFormat)
                mux.start()
            } else if(output>=0){
                if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0)
                    mux.writeSampleData(track,checkNotNull(codec.getOutputBuffer(output)),info)
                ended=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                codec.releaseOutputBuffer(output,false)
            }
        }
        mux.stop()
    } finally {
        codec.release()
        mux.release()
        bitmap.recycle()
    }
}

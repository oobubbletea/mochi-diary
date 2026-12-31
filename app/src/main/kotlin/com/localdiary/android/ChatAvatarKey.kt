package com.localdiary.android

import android.graphics.Color
import android.util.Base64
import com.localdiary.android.data.Person
import java.time.LocalDate
import kotlin.math.abs

// A colour summary plus 180 two-bit edge directions. No pixels, URI or OCR text.
internal class ChatAvatarKey private constructor(val day:LocalDate,private val data:ByteArray,private val version:Int) {
    val swatch get()=Color.rgb(value(0),value(1),value(2))
    private fun value(i:Int)=data[i].toInt() and 255
    fun encode()="$version:$day:"+Base64.encodeToString(data,Base64.NO_WRAP)
    fun similar(other:ChatAvatarKey,loose:Boolean=false):Boolean {
        val delta=(if(loose)27 else 15) + if(version != other.version) 8 else 0
        for(i in 0..5)if(abs(value(i)-other.value(i))>delta)return false
        var different=0
        var active=0
        for(i in 6 until data.size){
            for(shift in 0..6 step 2){
                if ((version==2 || other.version==2) && !interiorEdges[(i-6)*4+shift/2]) continue
                val a=(value(i) shr shift) and 3
                val b=(other.value(i) shr shift) and 3
                if(a+b!=0)active++
                if(a!=b)different+=if(a*b==0)1 else 2
            }
        }
        return active>=10 && different*100<=active*(if(loose)46 else 29)
    }
    companion object {
        private const val SIZE=51
        // Both the circular crop and the square crop contain this disk. Keep the
        // original edge numbering so v1 profiles still work without the source image.
        val interior=(0 until 100).filter { i ->
            val x=i%10*2-9
            val y=i/10*2-9
            x*x+y*y<=80
        }
        private val interiorEdges=buildList {
            for(i in 0 until 100){
                if(i%10!=9)add(i in interior && i+1 in interior)
                if(i<90)add(i in interior && i+10 in interior)
            }
        }
        fun read(s:String):ChatAvatarKey? {
            if(s.length !in 80..90 || !(s.startsWith("1:") || s.startsWith("2:")))return null
            return runCatching{
                val day=LocalDate.parse(s.substringAfter(':').substringBefore(':'))
                val bytes=Base64.decode(s.substringAfterLast(':'),Base64.NO_WRAP)
                require(bytes.size==SIZE)
                ChatAvatarKey(day,bytes,s.first().digitToInt())
            }.getOrNull()
        }
        fun fromGrid(rgb:IntArray):ChatAvatarKey? {
            require(rgb.size==100)
            val bytes=ByteArray(SIZE)
            for(channel in 0..2){
                fun v(p:Int)=(p shr (16-8*channel)) and 255
                val mean=interior.sumOf{v(rgb[it])}/interior.size
                bytes[channel]=mean.toByte()
                bytes[channel+3]=(interior.sumOf{abs(v(rgb[it])-mean)}/interior.size).toByte()
            }
            val light=rgb.map{(Color.red(it)*3+Color.green(it)*6+Color.blue(it))/10}
            var edge=0
            var active=0
            fun compare(i:Int,j:Int){
                if(!interiorEdges[edge]){edge++;return}
                val delta=light[j]-light[i]
                val direction=when {delta>16->1;delta< -16->2;else->0}
                if(direction!=0)active++
                val at=6+edge/4
                bytes[at]=(bytes[at].toInt() or (direction shl (edge%4*2))).toByte()
                edge++
            }
            for(i in rgb.indices){
                if(i%10!=9)compare(i,i+1)
                if(i<90)compare(i,i+10)
            }
            // A flat swatch or an empty avatar slot isn't enough to identify someone.
            return if(active<10)null else ChatAvatarKey(LocalDate.now(),bytes,2)
        }
    }
}

internal fun Person.knowsAvatar(key:ChatAvatarKey,loose:Boolean=false)=
    chatAvatars.any{ChatAvatarKey.read(it)?.similar(key,loose)==true}

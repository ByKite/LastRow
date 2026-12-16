package com.bykite.lastrow

import kotlin.math.roundToInt
import kotlin.math.hypot

data class Scene(val room:Room, val focus:Focus, val cm:Int, val seat:Int, val plan:Plan, val angle:Float, val rays:Boolean)

val lessonTitles = listOf("信号增益", "电压读数", "时间常数", "我的课件")
val detailNames = listOf("负号", "小数点", "指数负号", "标记区")
private val targets = listOf(Focus(), Focus(-.42,1.52,.055,.055), Focus(.49,1.71,.13,.034))

data class Session(
    val lesson:Int=0, val seat:Int=27, val cm:Int=0, val lift:Boolean=false,
    val room:Room=Room(), val marked:Focus=Focus(0.0,2.0125,.22,.11),
    val angle:Float=-18f, val rays:Boolean=false
) {
    val readFirst:Boolean get() = lesson==0 && seat==27 && cm==0 && !lift && room==Room()
    val focus:Focus get() = if (lesson==3) marked else targets[lesson].let { if(lift) it.copy(y=it.y+.55) else it }
    fun move(value:Int) = copy(cm=(value.coerceIn(-150,150)/5.0).roundToInt()*5)
    fun reset() = Session(marked=marked)
    fun select(i:Int) = copy(lesson=i,cm=0,lift=false)
    fun markImage(u:Double,v:Double,width:Int,height:Int,w:Double=marked.w,h:Double=marked.h):Session? {
        val scale=minOf(3.6/width,2.025/height)
        val halfX=width*scale/2
        val halfY=height*scale/2
        val x=(u-.5)*3.6
        val y=(.5-v)*2.025
        if(kotlin.math.abs(x)>halfX || kotlin.math.abs(y)>halfY || halfX<w/2 || halfY<h/2)return null
        return mark(.5+x.coerceIn(w/2-halfX,halfX-w/2)/3.6,.5-y.coerceIn(h/2-halfY,halfY-h/2)/2.025,w,h)
    }
    fun mark(u:Double,v:Double, w:Double=marked.w,h:Double=marked.h):Session {
        val x=((u-.5)*3.6).coerceIn(-1.8+w/2+.00001,1.8-w/2-.00001)
        val y=(3.025-v*2.025).coerceIn(1.0+h/2+.00001,3.025-h/2-.00001)
        return copy(marked=Focus(x,y,w,h))
    }
    fun solve() = Sight.plan(room,focus,cm)
    fun encode() = listOf("v1",lesson,seat,cm,lift,room.first,room.pitch,room.rise,room.heads,
        marked.x,marked.y,marked.w,marked.h,angle,rays).joinToString(";")

    companion object {
        fun read(raw:String,hasImage:Boolean):Session = runCatching {
            val v=raw.split(';')
            require(v.size==15 && v[0]=="v1")
            val s=Session(v[1].toInt(),v[2].toInt(),v[3].toInt(),v[4].toBooleanStrict(),
                Room(v[5].toDouble(),v[6].toDouble(),v[7].toDouble(),v[8].toBooleanStrict()),
                Focus(v[9].toDouble(),v[10].toDouble(),v[11].toDouble(),v[12].toDouble()),
                v[13].toFloat(),v[14].toBooleanStrict())
            require(s.lesson in 0..3 && (hasImage||s.lesson!=3) && s.seat in 0..29 && s.angle.isFinite())
            require(s.cm in -150..150 && s.cm%5==0 && s.room.first in 2.5..5.0 && s.room.pitch in .8..1.3 && s.room.rise in 0.0..0.2)
            with(s.marked) {
                require(w in .02..3.59 && h in .02..2.01 && kotlin.math.abs(x)+w/2<=1.8 && y-h/2>=1 && y+h/2<=3.025)
            }
            s
        }.getOrDefault(Session())
    }
}

fun trackCm(x:Float,width:Int) = (x/width*61).toInt().coerceIn(0,60)*5-150
fun seatLabel(i:Int) = "${i/5+1} 排 ${i%5+1} 座"
fun Plan.newlyBlocked(base:Plan) = hits.indices.filter { hits[it].covered>0 && base.hits[it].covered==0 }

// 90° keeps the closest corner seats in frame for every classroom preset.
fun screenPoint(eye:Pt, x:Double, y:Double):Pair<Double,Double> {
    val horizontal=hypot(eye.x,eye.z)
    val rise=2.0125-eye.y
    val dy=y-2.0125
    val distance=hypot(horizontal,rise)
    val depth=distance+(rise*dy-x*eye.x)/distance
    val width=2*depth
    return (x*eye.z/horizontal/width) to
        (-(dy*horizontal+x*eye.x*rise/horizontal)/distance/width*16/9)
}
fun shift(cm:Int) = when { cm<0 -> "左移 ${-cm} cm"; cm>0 -> "右移 $cm cm"; else -> "正中" }

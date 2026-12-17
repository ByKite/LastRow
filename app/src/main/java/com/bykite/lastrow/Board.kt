package com.bykite.lastrow

import android.content.res.Resources
import android.graphics.*
import kotlin.math.min

// The same pixels feed the shared-space screen and the rectified seat view.
object Board {
    const val W=1152
    const val H=648
    private const val UNIT=320f
    fun x(m:Double)=W/2+(m*UNIT).toFloat()
    fun y(m:Double)=H-((m-1)*UNIT).toFloat()
    fun area(f:Focus,rect:RectF=RectF()) = rect.apply {
        set(x(f.x-f.w/2),y(f.y+f.h/2),x(f.x+f.w/2),y(f.y-f.h/2))
    }

    fun make(resources:Resources, s:Session, own:Bitmap?):Bitmap {
        val out=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888)
        val c=Canvas(out)
        val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val ink=Color.rgb(19,55,55)
        val teal=Color.rgb(14,105,93)
        val f=s.focus
        val region=area(f)
        if(s.lesson==3 && own!=null){
            c.drawColor(Color.rgb(238,237,226))
            val scale=min(W.toFloat()/own.width,H.toFloat()/own.height)
            val dx=(W-own.width*scale)/2f
            val dy=(H-own.height*scale)/2f
            c.drawBitmap(own,null,RectF(dx,dy,W-dx,H-dy),p)
            return out
        }
        c.drawColor(Color.rgb(252,247,228))
        val img=BitmapFactory.decodeResource(resources,listOf(R.drawable.lesson,R.drawable.meter,R.drawable.filter)[s.lesson])
        val frame=RectF(45f,50f,359f,598f)
        val path=Path().apply {addRoundRect(frame,27f,27f,Path.Direction.CW)}
        c.save()
        c.clipPath(path)
        val bw=frame.height()*img.width/img.height
        c.drawBitmap(img,null,RectF(frame.centerX()-bw/2,frame.top,frame.centerX()+bw/2,frame.bottom),p)
        c.restore()
        img.recycle()
        fun text(str:String, px:Float, py:Float, size:Float, color:Int=ink, strong:Boolean=false){
            p.typeface=if(strong)Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            p.textSize=size
            p.color=color
            c.drawText(str,px,py,p)
        }
        text("0${s.lesson+1}    /    电子实验课",418f,84f,31f,teal,true)
        text(lessonTitles[s.lesson],416f,166f,63f,ink,true)
        p.color=Color.rgb(189,199,178)
        c.drawRect(418f,190f,1098f,194f,p)
        val cy=region.centerY()
        p.color=ink
        c.drawRect(region,p)
        when(s.lesson){
            0->text("6 dB",region.right+21,cy+43f,124f,ink,true)
            1->{
                text("3",region.left-70,cy+1f,111f,ink,true)
                text("3 V",region.right+6,cy+1f,111f,ink,true)
            }
            2->{
                text("10",region.left-134,cy+79f,110f,ink,true)
                text("3",region.right+8,cy+25f,69f,ink,true)
                text("s",region.right+81,cy+79f,96f,ink,true)
            }
        }
        return out
    }

    // Remember one renderer per room and seat. The slide, focus and lecturer can change independently.
    class SeatRenderer(room:Room,seat:Int) {
        private val eye=Sight.eye(seat,room)
        private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frame=Rect(0,0,W,H)
        private val marker=RectF()
        private val collar=Path().apply {
            moveTo(-.094f,.14f);lineTo(.094f,.14f);lineTo(0f,.24f);close()
        }
        private val head=Path().apply { addOval(-.108f,-.136f,.108f,.136f,Path.Direction.CW) }
        private val transform=run {
            val corners=floatArrayOf(0f,0f,W.toFloat(),0f,W.toFloat(),H.toFloat(),0f,H.toFloat())
            val projected=FloatArray(8)
            for(i in 0..3) {
                val (u,v)=screenPoint(eye,if(i==0||i==3)-1.8 else 1.8, if(i<2)3.025 else 1.0)
                projected[2*i]=((.5+u)*W).toFloat()
                projected[2*i+1]=((.5+v)*H).toFloat()
            }
            Matrix().takeIf { it.setPolyToPoly(corners,0,projected,0,4) }
        }

        private class Projection(val x:Float,val y:Float,val scale:Float)
        private val students=Array(if(room.heads) seat/5*5 else 0) { i ->
            val student=Sight.eye(i,room)
            val factor=eye.z/(eye.z-student.z)
            Projection(x(eye.x+(student.x-eye.x)*factor),y(eye.y+(student.y-.02-eye.y)*factor),UNIT*factor.toFloat())
        }
        private val factor=eye.z/(eye.z-1.0)
        private val teacherY=y(eye.y+(1.63-eye.y)*factor)
        private val unit=UNIT*factor.toFloat()

        fun drawSeat(c:Canvas,image:Bitmap,scene:Scene,original:Boolean,pin:Boolean,perspective:Boolean) {
            p.style=Paint.Style.FILL
            p.color=Color.BLACK
            p.strokeWidth=0f
            if(perspective && !original) {
                c.drawColor(Color.rgb(8,28,32))
                if(transform!=null) c.concat(transform)
                c.clipRect(0,0,W,H)
            }
            c.drawBitmap(image,null,frame,p)
            if(!original) {
                c.save()
                c.translate(x(eye.x+(scene.cm/100.0-eye.x)*factor),teacherY)
                c.scale(unit,unit)
                p.color=Color.rgb(134,67,41)
                c.drawRect(-.061f,.08f,.061f,.15f,p)
                p.color=Color.rgb(202,83,34)
                c.drawRect(-.23f,.14f,.23f,1.63f,p)
                p.color=Color.rgb(153,57,24)
                c.drawRect(-.23f,.14f,-.155f,1.63f,p)
                c.drawRect(.155f,.14f,.23f,1.63f,p)
                p.color=Color.rgb(255,217,150)
                c.drawPath(collar,p)
                c.drawRoundRect(.035f,.265f,.125f,.327f,.012f,.012f,p)
                p.color=Color.rgb(71,49,41)
                c.drawPath(head,p)
                c.clipPath(head)
                p.color=Color.rgb(171,108,70)
                c.drawOval(-.092f,-.086f,.092f,.132f,p)
                p.color=Color.rgb(71,49,41)
                c.drawOval(-.1f,-.128f,.095f,-.056f,p)
                c.drawCircle(-.037f,.004f,.009f,p)
                c.drawCircle(.037f,.004f,.009f,p)
                p.style=Paint.Style.STROKE
                p.strokeWidth=.007f
                c.drawCircle(-.037f,.004f,.031f,p)
                c.drawCircle(.037f,.004f,.031f,p)
                c.drawLine(-.008f,0f,.008f,0f,p)
                c.drawArc(-.024f,.04f,.024f,.078f,20f,140f,false,p)
                p.style=Paint.Style.FILL
                c.restore()
                for(i in students.indices) {
                    val student=students[i]
                    c.save()
                    c.translate(student.x,student.y)
                    c.scale(student.scale,student.scale)
                    p.color=if(i==scene.plan.hits[scene.seat].blocker) Color.rgb(113,61,48) else Color.rgb(38,61,65)
                    c.drawOval(-.103f,-.135f,.103f,.135f,p)
                    c.restore()
                }
            }
            if(pin) {
                p.color=Color.rgb(245,132,23)
                p.style=Paint.Style.STROKE
                p.strokeWidth=5f
                c.drawRect(area(scene.focus,marker),p)
            }
        }
    }
}

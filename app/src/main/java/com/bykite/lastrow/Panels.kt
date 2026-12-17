package com.bykite.lastrow

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import kotlin.math.roundToInt

object Palette {
    val panel=Color(0xFF10292B)
    val tile=Color(0xFF233F41)
    val line=Color(0xFF426062)
    val paper=Color(0xFFFFF4D9)
    val sage=Color(0xFFB3CBC4)
    val mint=Color(0xFF80E6CA)
    val amber=Color(0xFFFFC070)
    val coral=Color(0xFFFF927B)
    val moss=Color(0xFF1C504C)
    val clay=Color(0xFF743A33)
}
private val pill=RoundedCornerShape(14.dp)

@Composable fun Label(str:String, size:Int=19, color:Color=Palette.paper, bold:Boolean=false, lines:Int=1, mod:Modifier=Modifier) {
    Text(text=str, color=color, fontSize=size.sp, fontWeight=if(bold) FontWeight.SemiBold else FontWeight.Normal,
        maxLines=lines,overflow=TextOverflow.Ellipsis,modifier=mod)
}
@Composable fun Key(label:String, active:Boolean=false, bright:Boolean=false, mod:Modifier=Modifier, large:Boolean=false, action:()->Unit) {
    Box(mod.heightIn(min=if(large)68.dp else 53.dp).clip(pill)
        .background(if(bright)Palette.mint else if(active)Palette.moss else Palette.tile)
        .border(1.dp,if(active||bright)Palette.mint else Palette.line,pill)
        .clickable(role=Role.Button,onClick=action).padding(horizontal=14.dp,vertical=9.dp),contentAlignment=Alignment.Center) {
        Label(label,if(large)24 else 19,if(bright) Palette.panel else if(active) Palette.mint else Palette.paper,true)
    }
}
@Composable fun Panel(mod:Modifier, body:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(36.dp)
    Column(mod.clip(shape).background(Palette.panel).border(1.dp,Palette.line,shape)
        .padding(horizontal=26.dp,vertical=25.dp).verticalScroll(rememberScrollState()),
        verticalArrangement=Arrangement.spacedBy(11.dp),content=body)
}
@Composable private fun Strip(body:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),
        verticalAlignment=Alignment.CenterVertically,content=body)
}

private data class SeatPage(val lesson:Int,val seat:Int,val room:Room,val lift:Boolean)

@Composable fun SeatView(){
    val s by remember { derivedStateOf {
        with(Desk.panel.state) { SeatPage(lesson,seat,room,lift) }
    } }
    val renderer=remember(s.room,s.seat){ Board.SeatRenderer(s.room,s.seat) }
    val ctx=LocalContext.current
    val own=s.lesson==3
    val original=Desk.original
    val perspective=Desk.perspective && !original
    val image=Desk.slide?:return
    val pin=Desk.showArea
    Strip {
        Label("最后一排",34,Palette.paper,true,mod=Modifier.weight(1f))
        Label("LAST ROW    /    01",17,Palette.mint,true)
    }
    Strip {
        Label(seatLabel(s.seat),25,Palette.amber,true)
        Label(if(original)"课件原图" else "距幕 %.1f m".format(Sight.eye(s.seat,s.room).z),18,Palette.sage,mod=Modifier.weight(1f))
        Key(if(perspective)"放大幕面" else "按距离看",perspective){
            Desk.original=false
            Desk.perspective=!perspective
        }
    }
    val pick=if(own&&!perspective)Modifier.pointerInput(image) {
        detectTapGestures { pos->
            val bitmap=Desk.own ?: return@detectTapGestures
            val mark=Desk.state.markImage((pos.x/size.width).toDouble(), (pos.y/size.height).toDouble(),bitmap.width,bitmap.height)
            if(mark==null) Desk.notice("请点在课件图像内") else {
                Desk.showArea=true
                Desk.set(mark)
            }
        }
    } else Modifier
    Canvas(Modifier.fillMaxWidth().aspectRatio(16/9f).clip(pill).then(pick).semantics {
        contentDescription=if(own)"点选课件重点" else if(original)"未遮挡课件" else "座位的课件投影"
    }){
        val scene=Desk.panel.scene
        val c=drawContext.canvas.nativeCanvas
        val level=c.save()
        try{
            c.scale(size.width/Board.W,size.height/Board.H)
            c.clipRect(0,0,Board.W,Board.H)
            renderer.drawSeat(c,image,scene,original,pin,perspective)
            if(BuildConfig.DEBUG)Desk.seatDrawn(scene)
        }finally{ c.restoreToCount(level) }
    }
    SeatStatus(s.lesson,original,perspective)
    Strip {
        Key(if(original)"回到该座" else "看原课件",original,mod=Modifier.weight(1f)){Desk.original=!original}
        Key(if(pin)"隐藏标记" else "标出重点",pin,mod=Modifier.weight(1f)){Desk.showArea=!pin}
        if(own){
            Key("切换框大小",mod=Modifier.weight(1f)){
                val f=Desk.state.marked
                val narrow=f.w>.15
                Desk.showArea=true
                Desk.own?.let { Desk.set(Desk.state.markImage(f.x/3.6+.5,(3.025-f.y)/2.025,it.width,it.height,if(narrow).1 else .22,if(narrow).05 else .11) ?: Desk.state) }
            }
        }else{
            Key(if(s.lift)"还原高度" else "上移 55 cm",s.lift,mod=Modifier.weight(1f)){
                Desk.original=false
                Desk.set(Desk.state.copy(lift=!s.lift))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
    Label("换一页试讲",18,Palette.sage)
    Strip {
        repeat(3){ i->Key(lessonTitles[i],s.lesson==i,mod=Modifier.weight(1f)){Desk.choose(i)} }
        if(Desk.own!=null)Key("我的课件",own,mod=Modifier.weight(1f)){Desk.choose(3)}
    }
    var importing by remember { mutableStateOf(false) }
    var confirm by remember(Desk.own,importing) { mutableStateOf(false) }
    LaunchedEffect(confirm){if(confirm){kotlinx.coroutines.delay(3700);confirm=false}}
    Strip {
        Key(if(importing)"收起" else "导入图片",importing){importing=!importing}
        if(importing){
            Key("系统选图"){SlideImport.open(ctx)}
            Key("读取文件"){SlideImport.loadDrop(ctx)}
            Key(if(confirm)"确认清除" else "清除缓存"){
                if(confirm)Desk.clear()
                confirm=!confirm
            }
        } else Label("PNG / JPEG   ·   仅存本机",18,Palette.sage)
    }
    val tip=if(importing)"Android/data/com.bykite.lastrow/files/\ncourse.png 或 course.jpg，最大 12 MB。" else "只分析选中的符号，不判断整页能否读懂。"
    Label(Desk.message.ifEmpty{tip},17,if(Desk.message.isEmpty())Palette.sage else Palette.amber,lines=3)
}

@Composable private fun SeatStatus(lesson:Int,original:Boolean,perspective:Boolean) {
    val view by remember { derivedStateOf { with(Desk.panel.scene){ plan.hits[seat] } } }
    val title=detailNames[lesson]
    val opening=Desk.opening
    val issue=when(view.covered){0->"无遮挡";51->"完全被挡";else->"部分被挡"}
    val cause=when(view.blocker){-1->"讲者挡住中心";-2->if(view.covered==0)"中心和边缘畅通" else "中心畅通，边缘受挡";else->seatLabel(view.blocker)+" 挡住中心"}
    if(opening) Label("你读到的是多少 dB？",23,Palette.paper,true)
    else Strip {
        Label("本席$title · $issue",23,if(view.covered==0)Palette.mint else Palette.coral,true,mod=Modifier.weight(1f))
        Label("${view.covered} / 51 点受阻",19,Palette.sage)
    }
    Label(when{
        opening->"记住读数，再让讲者左移 25 cm。"
        lesson==3 && original->"点图标记要检查的笔画，再切回座位。"
        perspective->"$cause   ·   水平视场 90° 模拟"
        else->"$cause   ·   幕面放大示意"},18,Palette.sage)
}

@Composable private fun PositionTrack(){
    fun fromX(x:Float,w:Int){ Desk.move(trackCm(x,w)) }
    Canvas(Modifier.fillMaxWidth().height(56.dp).semantics {
        val cm=Desk.panel.state.cm
        contentDescription="讲者横向站位"
        stateDescription=shift(cm)
        progressBarRangeInfo=ProgressBarRangeInfo(cm.toFloat(),-150f..150f,59)
        setProgress { Desk.move(it.roundToInt());true }
    }.pointerInput(Unit){detectTapGestures{fromX(it.x,size.width)}}
     .pointerInput(Unit){detectHorizontalDragGestures(
        onDragEnd=Desk::finishDrag,onDragCancel=Desk::finishDrag
    ){change,_->Desk.drag(trackCm(change.position.x,size.width))}}) {
        val scene=Desk.panel.scene
        val plan=scene.plan
        val step=size.width/61
        val lowest=plan.counts.minOrNull()
        plan.counts.forEachIndexed{i,n->
            val color=when{n==0->Palette.mint;n==lowest->Palette.amber;n<=5->Palette.coral;else->Color(0xFFD2664E)}
            val height=(9+minOf(17,n)).dp.toPx()
            drawRect(color,Offset(i*step,center.y-height*.5f),Size(step+.3f,height))
        }
        val x=((scene.cm+150)/5+.5f)*step
        drawCircle(Palette.panel,13.dp.toPx(),Offset(x,center.y))
        drawCircle(Palette.paper,9.dp.toPx(),Offset(x,center.y))
        val bx=((plan.bestCm+150)/5+.5f)*step
        drawCircle(Palette.amber,4.dp.toPx(),Offset(bx,size.height-5.dp.toPx()))
    }
}

private val seatShape=RoundedCornerShape(10.dp)

@Composable private fun RowScope.SeatCell(index:Int,blocked:Boolean,chosen:Boolean) {
    Box(Modifier.weight(1f).height(47.dp)
        .background(if(blocked)Palette.clay else Palette.moss,seatShape)
        .then(if(chosen)Modifier.border(3.dp,Palette.amber,seatShape)else Modifier)
        .semantics{contentDescription=seatLabel(index)+if(blocked)" 受挡" else " 畅通";selected=chosen}
        .clickable(role=Role.Button){Desk.seat(index)},contentAlignment=Alignment.Center) {
        Label(if(blocked)"×" else "○",23,if(blocked)Palette.paper else Palette.mint,true)
    }
}

@Composable private fun SeatRow(row:Int,mask:Int,selected:Int) {
    Strip {
        Label("${row+1}",18,Palette.sage,mod=Modifier.width(18.dp))
        repeat(5){ col->
            val i=row*5+col
            SeatCell(i,mask and (1 shl col)!=0,i==selected)
        }
    }
}

@Composable private fun SeatMap() {
    val mask by remember { derivedStateOf { Desk.panel.scene.plan.blockedMask } }
    val seat by remember { derivedStateOf { Desk.panel.state.seat } }
    val lesson by remember { derivedStateOf { Desk.panel.state.lesson } }
    val num=Integer.bitCount(mask)
    val opening=Desk.opening
    Strip {
        Label("$num / 30",36,if(num==0)Palette.mint else Palette.coral,true)
        Label(if(opening)"席的重点区域受挡" else "席的${detailNames[lesson]}受挡",22)
    }
    Label("前排在上     × 受挡     ○ 畅通     金框为当前座",17,Palette.sage)
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        repeat(6){row-> SeatRow(row,(mask ushr (row*5)) and 31,if(seat/5==row)seat else -1) }
    }
}

@Composable private fun PositionLabel(){
    val cm=Desk.panel.state.cm
    Strip {
        Label("讲者站位  /  cm",20,Palette.sage,mod=Modifier.weight(1f))
        Label(shift(cm),22,Palette.amber,true)
    }
}

@Composable fun Seating(){
    if(Pane.EYE.mounted==null && Desk.message.isNotEmpty()) Label(Desk.message,17,Palette.amber,lines=2)
    var adjust by remember { mutableStateOf(false) }
    Strip {
        Label(if(adjust)"教室设置" else "全班视线",31,Palette.paper,true,mod=Modifier.weight(1f))
        Key(if(adjust)"返回选座" else "调教室",adjust){adjust=!adjust}
    }
    if(adjust){
        val room by remember { derivedStateOf { Desk.panel.state.room } }
        RoomSettings(room)
        return
    }
    SeatMap()
    PositionLabel()
    PositionTrack()
    Strip{
        Key("左移 5",mod=Modifier.weight(1f)){Desk.move(Desk.state.cm-5)}
        Key("回正中",mod=Modifier.weight(1f)){Desk.move(0)}
        Key("右移 5",mod=Modifier.weight(1f)){Desk.move(Desk.state.cm+5)}
    }
    Suggestion()
}

@Composable private fun Suggestion(){
    val (s,scene,base)=Desk.panel
    val plan=scene.plan
    val num=plan.counts[(s.cm+150)/5]
    val best=plan.bestCm
    val min=plan.counts[(best+150)/5]
    val lost=remember(plan,base){plan.newlyBlocked(base)}
    val opening=Desk.opening
    val action=when{
        opening -> "左移 25 cm  ·  再读一次"
        num==0 && s.cm==0 && !s.lift -> "换一页试讲"
        num==0 -> "复看最初站位"
        s.cm==best -> "查看仍受挡的座位"
        else -> "${shift(best-s.cm)}  ·  预计剩 $min 席受挡"
    }
    Key(action,bright=lost.isEmpty() || plan.hits[s.seat].covered>0,mod=Modifier.fillMaxWidth()){
        when{
            opening->Desk.move(-25)
            num==0 && s.cm==0 && !s.lift->Desk.choose((s.lesson+1)%3)
            num==0->{Desk.original=false;Desk.set(Desk.state.copy(cm=0,lift=false))}
            s.cm==best->Desk.seat((1..30).map{(s.seat+it)%30}.first{plan.hits[it].covered>0})
            else->Desk.move(best)
        }
    }
    val note=when{
        s.room.heads&&min>0->"前排也会挡住视线，试试上移重点。"
        num==0->"当前重点无遮挡，换页后请重新检查。"
        plan.hits[s.seat].covered==0 ->"这席能看到，别的同学呢？点 × 换座。"
        else->"拖动色带移动讲者，金点为建议位置。"
    }
    if(lost.isNotEmpty()) {
        val restored=base.counts[30]-num+lost.size
        Key("${restored} 席恢复，${lost.size} 席新受挡  ·  换座看",bright=plan.hits[s.seat].covered==0,mod=Modifier.fillMaxWidth()) {
            Desk.seat(lost.lastOrNull { it<s.seat } ?: lost.last())
        }
    } else Label(note,17,Palette.sage,lines=2)
}

@Composable private fun RoomSettings(r:Room){
    Label("模拟教室   ·   幕宽 3.60 m，底高 1.00 m",18,Palette.sage)
    Strip{
        Key("空座",!r.heads,mod=Modifier.weight(1f)){Desk.set(Desk.state.copy(room=r.copy(heads=false)))}
        Key("计入前排头部",r.heads,mod=Modifier.weight(1f)){Desk.set(Desk.state.copy(room=r.copy(heads=true)))}
    }
    @Composable fun choices(title:String,values:List<Double>,current:Double,change:(Double)->Room){
        Label(title,19,Palette.sage)
        Strip{
            for(v in values)Key("%.2f m".format(v),v==current,mod=Modifier.weight(1f)){
                Desk.set(Desk.state.copy(room=change(v)))
            }
        }
    }
    choices("第一排距幕布",listOf(2.5,3.5,5.0),r.first){r.copy(first=it)}
    choices("前后排间距",listOf(.8,1.0,1.3),r.pitch){r.copy(pitch=it)}
    choices("每排地面抬升",listOf(0.0,.14,.20),r.rise){r.copy(rise=it)}
    Label("讲者距幕 1 m，坐姿眼高 1.20 m。视线连到标记中心，座位颜色按整个标记区计算。",18,Palette.sage,lines=3)
    Key("恢复默认教室",mod=Modifier.fillMaxWidth()){ Desk.set(Desk.state.copy(room=Room())) }
}

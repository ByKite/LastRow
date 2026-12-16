package com.bykite.lastrow

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.design.windows.ToolbarDefaults
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import kotlinx.coroutines.*

class LaunchActivity:SpatialLaunchActivity()

class LastRowApplication:Application() {
    override fun onCreate() {
        super.onCreate()
        Desk.init(this)
        launch(::mainApp)
    }
}

object Desk {
    private lateinit var app:Application
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var interacted=false
    var state by mutableStateOf(Session())
        private set
    var scene by mutableStateOf(with(state) { Scene(room,focus,cm,seat,solve(),angle,rays) })
        private set
    var own by mutableStateOf<Bitmap?>(null)
        private set
    private val prefs get()=app.getSharedPreferences("practice",0)
    var message by mutableStateOf("")
        private set
    var slide by mutableStateOf<Bitmap?>(null)
        private set
    var original by mutableStateOf(false)
    var perspective by mutableStateOf(false)
    var showArea by mutableStateOf(false)
    private var noticeJob:Job?=null

    fun init(application:Application) {
        app=application
        val stored=prefs.getString("session","").orEmpty()
        val initial=Session.read(stored,false)
        set(initial,refresh=true,persist=false)
        scope.launch {
            val image=withContext(Dispatchers.IO){ SlideImport.restore(application) }
            if(image!=null && own==null) {
                own=image
                if(!interacted && prefs.getLong("image",0)==SlideImport.stamp(application)) set(Session.read(stored,true),refresh=true,persist=false)
            }
        }
    }
    fun notice(text:String) {
        message=text
        noticeJob?.cancel()
        noticeJob=scope.launch { delay(5500);message="" }
    }
    fun imported(bitmap:Bitmap) {
        own=bitmap
        original=true
        showArea=true
        set(state.select(3).copy(marked=Session().marked),refresh=true)
        notice("已载入本地课件，点图标记重点")
    }
    fun clear() {
        if(state.lesson==3) choose(0)
        own=null
        SlideImport.clear(app)
    }
    fun choose(i:Int) {
        if(i==3 && own==null) return
        original=i==3
        showArea=i==3
        set(state.select(i))
    }
    fun reset() {
        original=false
        perspective=false
        showArea=false
        set(state.reset())
    }
    fun move(cm:Int) { original=false; set(state.move(cm)) }
    fun seat(index:Int) { original=false; set(state.copy(seat=index)) }
    fun set(next:Session,refresh:Boolean=false,persist:Boolean=true) {
        val prev=state
        if(next.lesson==3 && own==null)return
        if(!refresh && prev==next)return
        val recalc=prev.cm!=next.cm || prev.room!=next.room || prev.focus!=next.focus
        val plan=if(recalc)next.solve() else scene.plan
        val boardChanged=refresh||prev.lesson!=next.lesson||prev.lift!=next.lift
        if(boardChanged)slide=Board.make(app.resources,next,own)
        state=next
        scene=with(next) { Scene(room,focus,cm,seat,plan,angle,rays) }
        if(persist) {
            interacted=true
            val edit=prefs.edit().putString("session",next.encode())
            if(refresh && next.lesson==3)edit.putLong("image",SlideImport.stamp(app))
            edit.apply()
        }
        if(recalc||prev.seat!=next.seat||boardChanged||prev.rays!=next.rays) {
            Log.i("LastRow","case=${next.lesson} seat=${next.seat} cm=${next.cm} lift=${next.lift} heads=${next.room.heads} rays=${next.rays} hit=${plan.hits[next.seat].covered} blocked=${plan.counts[(next.cm+150)/5]} best=${plan.bestCm}")
        }
    }
}

private const val STAGE="last_stage"
private const val AGAIN="last_again"
internal enum class Pane(val id:String){
    STUDIO(STAGE), EYE("last_eye"), SEATS("last_seats");
    var mounted by mutableStateOf<String?>(null)
    @Composable fun Track(tag:String=id) {
        DisposableEffect(tag){ mounted=tag; onDispose{ if(mounted==tag) mounted=null } }
    }
    fun toggle(nav:SpatialNavigator) {
        try {
            val handle=mounted
            if(handle==null) nav.openWindowContainer(if(this==STUDIO) AGAIN else id) else nav.closeWindowContainer(handle)
        }catch(e:RuntimeException) { Log.e("LastRow","window $id",e);Desk.notice("窗口未能打开，请重试") }
    }
}

@Composable private fun WindowContainerScope.Stage(tag:String) {
    Pane.STUDIO.Track(tag)
    val nav=LocalSpatialNavigator.current
    val s=Desk.state
    PicoTheme {
        Box(Modifier.windowConstraints(1100.dp,960.dp,1100.dp)) {
            Desk.slide?.let { bitmap ->
                this@Stage.Classroom(Modifier.fillMaxSize(),Desk.scene,bitmap,Desk::seat,Desk::move) {
                    if(it.isFinite()) Desk.set(Desk.state.copy(angle=it%360f))
                }
            }
            Toolbar(contentConfiguration=ToolbarDefaults.contentConfiguration(
                enableMaterial=false,backgroundColor=Palette.panel,cornerSize=24.dp,
                contentPadding=PaddingValues(horizontal=14.dp,vertical=12.dp)
            )){
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Key("座位视角",Pane.EYE.mounted!=null){Pane.EYE.toggle(nav)}
                    Key("选座台",Pane.SEATS.mounted!=null){Pane.SEATS.toggle(nav)}
                    Key(if(s.rays)"收起视线" else "展开视线"){ Desk.set(s.copy(rays=!s.rays)) }
                    Key(if(s.angle==69f)"回到正面" else "转到侧面"){Desk.set(s.copy(angle=if(s.angle==69f)-18f else 69f))}
                    Key("左移25cm"){Desk.move(s.cm-25)}
                    Key("推荐站位",bright=true){Desk.move(Desk.scene.plan.bestCm)}
                    Key("重来"){Desk.reset()}
                }
            }
        }
    }
}
fun mainApp(scope:SpatialAppScope)=with(scope) {
    DefaultWindowContainer {
        val nav=LocalSpatialNavigator.current
        Stage(STAGE)
        LaunchedEffect(Unit) {
            for(p in listOf(Pane.EYE,Pane.SEATS)){
                delay(330)
                if(p.mounted==null)p.toggle(nav)
            }
        }
    }
    WindowContainer(id=AGAIN,form=Form.Volumetric,defaultSize=WindowContainerSize(width=1100.dp,height=960.dp,depth=1100.dp),
        resizeType=ContainerResizeType.ContentSize,worldScale=WorldScale.Fixed,enableMaterialBackground=false,
        placement={
            val anchor=containers.firstOrNull{it.id==Pane.EYE.id}
            if(anchor!=null)Placement.right(anchor,14.dp) else Placement.none()
        }){ Stage(AGAIN) }
    for(p in listOf(Pane.EYE,Pane.SEATS)){
        val left=p==Pane.EYE
        val w=if(left)626.dp else 554.dp
        val h=886.dp
        WindowContainer(id=p.id,form=Form.Planar,defaultSize=WindowContainerSize(width=w,height=h),
            resizeType=ContainerResizeType.ContentSize,worldScale=WorldScale.Dynamic,enableMaterialBackground=false,
            placement={
                val anchor=containers.firstOrNull{it.id==STAGE||it.id==AGAIN}?:containers.firstOrNull{it.id!=p.id}
                when { anchor==null->Placement.none();left->Placement.left(anchor,12.dp);else->Placement.right(anchor,12.dp) }
            }){
            p.Track()
            val nav=LocalSpatialNavigator.current
            PicoTheme {
                Panel(Modifier.windowConstraints(w,h)) {
                    if(Pane.STUDIO.mounted==null)Key("重新打开教室"){Pane.STUDIO.toggle(nav)}
                    if(left)SeatView() else Seating()
                }
            }
        }
    }
}

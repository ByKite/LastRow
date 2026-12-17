package com.bykite.lastrow

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlin.math.*

private const val TAG = "LastRow3D"
private fun transform(x: Float = 0f, y: Float = 0f, z: Float = 0f, pitch: Float = 0f, yaw: Float = 0f) =
    TransformComponent(Vector3(x,y,z), EulerAngles(pitch,yaw,0f), Vector3.ONE)

private class ClassroomStage {
    private val entities = mutableListOf<Entity>()
    private val resources = mutableListOf<Resource>()
    private val seats = mutableListOf<Entity>()
    private lateinit var frame: Entity
    private lateinit var orbit: Entity
    private lateinit var room: Entity
    private lateinit var teacher: Entity
    private lateinit var bestPosition: Entity
    private lateinit var furniture: MeshResource
    private lateinit var overlays: OverlayMeshes
    private lateinit var trackMesh: MeshResource
    private lateinit var markerMesh: StreamingMesh
    private lateinit var rayMesh: StreamingMesh
    private lateinit var selectionMesh: StreamingMesh
    private lateinit var rays: Entity
    private lateinit var screen: UnlitMaterial
    private var active: TextureResource? = null
    private var retiring: TextureResource? = null
    private var slideId = -1
    private var last: Scene? = null
    private var scale = .09f
    private val bounds = BoundingBox(Vector3(0f,1.5f,5.8f),Vector3(3.1f,1.9f,6.4f))
    private val option = TextureCreateOption().apply {
        colorSpace = TextureColorSpace.SRGB
        mipmapMode = TextureMipmapMode.NONE
    }
    private val sampler = MaterialTextureSampler().apply {
        sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        magFilter = SamplerMagFilter.LINEAR
        minFilter = SamplerMinFilter.LINEAR
    }

    private fun <T: Resource> own(resource: T): T = resource.also {
        it.toGlobal()
        resources.add(it)
    }

    private fun node(parent: Entity?, pose: TransformComponent = transform(), entity: Entity = Entity()): Entity {
        entities.add(entity)
        entity.components.set(pose)
        parent?.addChild(entity)
        return entity
    }

    private fun mesh(model: MeshModel, name: String) =
        own(MeshResource.createWithMeshModel(model,bounds,name))

    private inner class StreamingMesh(model: MeshModel, val name: String, val layout: OverlayStream) {
        private var streaming = true
        val resource = try {
            own(layout.create(model,bounds,name))
        } catch (e: Exception) {
            Log.w(TAG,"$name stream creation failed, using MeshModel",e)
            streaming = false
            mesh(model,name)
        }

        fun update(next: MeshModel, newRoom: Boolean = false) {
            if (streaming) {
                try {
                    layout.update(newRoom) { slot ->
                        check(resource.updateRawMeshVertexBuffer(slot) { layout.write(slot,next,it) }) {
                            "Vertex buffer $slot rejected"
                        }
                    }
                    return
                } catch (e: Exception) {
                    Log.w(TAG,"$name stream update failed, using MeshModel",e)
                    streaming = false
                }
            }
            check(resource.replaceWithMeshModel(next,bounds))
        }
    }

    private fun plain() = own(UnlitMaterial.create(BlendingMode.OPAQUE)).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.NONE)
    }

    fun create(s: Scene, slide: Bitmap, add: (Entity) -> Unit) {
        frame = node(null,transform(y=.071f,pitch=28f))
        orbit = node(frame)
        room = node(orbit)
        teacher = node(room)
        val colors = own(TextureResource.create(classroomPalette(),option))
        val swatches = MaterialTextureParameter(colors,sampler,0)
        val markers = plain().apply {
            setBaseColorTextureParameter(swatches)
            setCullingMode(MaterialCullingMode.BACK)
        }
        screen = plain()
        project(slide)
        furniture = mesh(roomMesh(s.room),"auditorium")
        overlays = OverlayMeshes(s)
        trackMesh = mesh(overlays.track,"position-track")
        markerMesh = StreamingMesh(overlays.seats,"seat-markers",OverlayStream.SEATS)
        rayMesh = StreamingMesh(overlays.lines,"sightlines",OverlayStream.LINES)
        selectionMesh = StreamingMesh(overlays.selected,"selected-seat",OverlayStream.LINES)
        node(room,entity=ModelEntity(furniture,markers))
        node(room,entity=ModelEntity(trackMesh,markers))
        node(room,entity=ModelEntity(markerMesh.resource,markers))
        node(room,entity=ModelEntity(selectionMesh.resource,markers))
        rays = node(room,entity=ModelEntity(rayMesh.resource,markers))
        bestPosition = node(room,entity=ModelEntity(mesh(bestPositionMesh(),"suggestion"),markers))
        node(room,entity=ModelEntity(mesh(slideMesh(),"screen"),screen))
        node(teacher,entity=ModelEntity(mesh(lecturerMesh(),"speaker"),markers))
        place(s)

        val physics = own(PhysicsMaterialResource())
        fun hit(entity: Entity, shape: ShapeResource) {
            entity.components.set(InteractableComponent())
            entity.components.set(CollisionComponent(collisionShape=listOf(shape),physicsMaterial=physics))
        }
        val seat = own(ShapeResource.createBox(Vector3(.81f,.37f,.60f)))
        repeat(30) { i ->
            val e = node(room)
            seats.add(e)
            placeSeat(i,s.room)
            hit(e,seat)
        }
        speakerHandle = node(teacher,transform(y=.94f))
        hit(speakerHandle,own(ShapeResource.createBox(Vector3(.74f,1.84f,.46f))))
        val backdrop = node(null,transform(z=-.505f))
        hit(backdrop,own(ShapeResource.createBox(Vector3(1.046f,.86f,.015f))))
        add(frame)
        add(backdrop)
        last = s
        Log.i(TAG,"ready seat=${s.seat} cm=${s.cm} angle=${s.angle}")
    }

    private lateinit var speakerHandle: Entity
    private fun placeSeat(i: Int, room: Room) {
        val p = Sight.eye(i,room)
        seats[i].components.get<TransformComponent>()?.setPosition(
            Vector3(p.x.toFloat(),p.y.toFloat()-.21f,p.z.toFloat()-.045f))
    }

    private fun place(s: Scene) {
        val old = last
        if (old?.room != s.room) {
            val end = Sight.eye(29,s.room).z + .54
            val diagonal = hypot(end+.50,6.04)
            val pitch = Math.toRadians(28.0)
            scale = min(1.035/diagonal,.777/(diagonal*sin(pitch) + 3.65*cos(pitch))).toFloat()
            frame.components.get<TransformComponent>()?.setScaleVector(Vector3(scale,scale,scale))
            room.components.get<TransformComponent>()?.setPosition(Vector3(0f,-1.49f,((.4-end)/2).toFloat()))
        }
        if (old?.angle != s.angle) orbit.components.get<TransformComponent>()?.setEulerAngles(EulerAngles(0f,s.angle,0f))
        if (old?.cm != s.cm) teacher.components.get<TransformComponent>()?.setPosition(Vector3(s.cm*.01f,0f,1f))
        if (old?.plan?.bestCm != s.plan.bestCm) bestPosition.components.get<TransformComponent>()?.setPosition(Vector3(s.plan.bestCm*.01f,0f,0f))
        if (old?.rays != s.rays) rays.enabled = s.rays
    }

    private fun project(slide: Bitmap) {
        if (active != null && slideId == slide.generationId) return
        val next = TextureResource.create(slide,option)
        try {
            screen.setBaseColorTextureParameter(MaterialTextureParameter(next,sampler,0))
        } catch (e: Exception) {
            if (next.valid) next.close()
            throw e
        }
        // Keep the previous texture alive until the next submission reaches the compositor.
        retiring?.takeIf { it.valid }?.close()
        retiring = active
        active = next
        slideId = slide.generationId
    }

    fun update(s: Scene, slide: Bitmap) {
        val old = last ?: return
        project(slide)
        if (old == s) return
        val begin=if(BuildConfig.DEBUG) java.lang.System.nanoTime() else 0L
        if (old.room != s.room) {
            check(furniture.replaceWithMeshModel(roomMesh(s.room),bounds))
            seats.indices.forEach { placeSeat(it,s.room) }
        }
        val next = overlays.next(old,s)
        if (overlays.track !== next.track) check(trackMesh.replaceWithMeshModel(next.track,bounds))
        if (overlays.seats !== next.seats) markerMesh.update(next.seats,old.room!=s.room)
        if (overlays.lines !== next.lines) rayMesh.update(next.lines)
        if (overlays.selected !== next.selected) selectionMesh.update(next.selected)
        place(s)
        overlays = next
        last = s
        if(BuildConfig.DEBUG) Desk.modelUpdated(s,begin)
    }

    var dragging = false
    private var speaker = false
    private var yaw = 0f
    private var offset = 0f
    private var sentCm = 0
    private var ended = 0L

    fun begin(target: Entity?, s: Scene) {
        dragging = true
        speaker = last != null && target == speakerHandle
        yaw = s.angle
        offset = s.cm.toFloat()
        sentCm = s.cm
    }

    fun drag(dx: Float, move: (Int) -> Unit, turn: (Float) -> Unit) {
        if (!dragging || !dx.isFinite()) return
        if (speaker) {
            val projected = cos(Math.toRadians(yaw.toDouble())).toFloat()
            val direction = if (projected < 0f) -1f else 1f
            offset = (offset+dx*100f*direction/(scale*abs(projected).coerceAtLeast(.55f))).coerceIn(-150f,150f)
            val cm = (offset/5f).roundToInt()*5
            if (cm != sentCm) {
                sentCm = cm
                move(cm)
            }
        } else {
            yaw = (yaw+dx*136f) % 360f
            turn(yaw)
        }
    }

    fun end() {
        dragging = false
        ended = SystemClock.uptimeMillis()
        Log.i(TAG,"drag speaker=$speaker cm=$sentCm angle=$yaw")
    }

    fun tap(target: Entity?, select: (Int) -> Unit) {
        if (dragging || SystemClock.uptimeMillis()-ended < 120L) return
        val i = seats.indexOfFirst { it==target }
        if (i >= 0) {
            Log.i(TAG,"seat=$i")
            select(i)
        }
    }

    fun dispose() {
        last = null
        fun release(action: () -> Unit) {
            try { action() } catch (e: Exception) { Log.e(TAG,"release",e) }
        }
        entities.asReversed().forEach { e -> release {
            if (e.valid) { e.removeFromParent(); e.destroy() }
        } }
        resources.asReversed().forEach { resource -> release { if (resource.valid) resource.close() } }
        release { active?.takeIf { it.valid }?.close() }
        release { retiring?.takeIf { it.valid }?.close() }
        active = null
        retiring = null
        resources.clear()
        entities.clear()
        seats.clear()
    }
}

// Keep gesture handling and the SpatialView itself out of the per-position composition.
@Composable private fun ApplyScene(stage: ClassroomStage, current: () -> Scene, slide: Bitmap) {
    val scene = current()
    SideEffect {
        try {
            stage.update(scene,slide)
        } catch (e: Exception) { Log.e(TAG,"Could not update classroom",e) }
    }
}

@Composable
fun WindowContainerScope.Classroom(
    modifier: Modifier, scene: () -> Scene, slide: Bitmap, onSeat: (Int) -> Unit,
    onMove: (Int) -> Unit, onEnd: () -> Unit, onTurn: (Float) -> Unit
) {
    val stage = remember { ClassroomStage() }
    val metresPerPixel = with(LocalPhysicalLengthConverter.current) {
        dpToLength(1.dp, LengthUnit.Meters) / density
    }
    val context = LocalContext.current
    ApplyScene(stage,scene,slide)
    val select by rememberUpdatedState(onSeat)
    val move by rememberUpdatedState(onMove)
    val finish by rememberUpdatedState(onEnd)
    val turn by rememberUpdatedState(onTurn)
    DisposableEffect(stage) { onDispose { if (stage.dragging) finish(); stage.dispose() } }
    Box(modifier) {
        SpatialView(
            modifier = Modifier.pointerInput(stage,metresPerPixel) {
                detectSpatialDragGesture(
                    context = context, targetedToEntity = TargetEntity.any(),
                    onDragStart = { _, v -> stage.begin(v.targetEntity,scene()) },
                    onDragCancel = { stage.end(); finish() }, onDragEnd = { stage.end(); finish() },
                    onDrag = { stage.drag(it.dragAmount.x * metresPerPixel,move,turn) }
                )
            }.pointerInput(stage) {
                detectSpatialTapGesture(context,TargetEntity.any()) { stage.tap(it.targetEntity,select) }
            },
            initial = { content, _ ->
                try {
                    stage.create(scene(),slide) { content.addEntity(it) }
                } catch (e: Exception) {
                    Log.e(TAG,"Could not initialize classroom",e)
                    stage.dispose()
                }
            }
        )
    }
}

package com.bykite.lastrow

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import kotlin.math.*

private const val SHADES = 8

// Each solid samples one swatch, so furniture and architecture can share a single material.
private enum class Swatch(val rgb: Int) {
    BASE(0x142B32), SLATE(0x22454B), TEAL(0x387377), GLASS(0x99D2CB),
    EARTH(0x935636), OAK(0xD18B51), HONEY(0xE5A868), BIRCH(0xF5CC92),
    STONE(0xC0AA86), CREAM(0xEDDAC0), WHITE(0xFFF5DF), GRAPHITE(0x332A31),
    SKIN(0xF6BC8D), AMBER(0xFFBC43), COAT(0xFF6C1D), CORAL(0xFF5E50),
    MINT(0x48F5C8), BRICK(0xD2664E), SKY(0x719FBE)
}

internal fun classroomPalette(): Bitmap {
    val width = Swatch.entries.size * SHADES * 16
    return Bitmap.createBitmap(IntArray(width * 32) {
        val tile = it % width / 16
        val paint = Swatch.entries[tile / SHADES]
        val light = 1.0 - .064 * (tile % SHADES)
        val grain = when (paint) {
            Swatch.OAK, Swatch.HONEY, Swatch.BIRCH -> {
                val y = it / width + sin(it % 16 * .32) * 1.4
                (5*sin(y*1.3) + 3*cos(y*.6)).roundToInt()
            }
            else -> 0
        }
        val rgb = paint.rgb + grain*0x010101
        fun shade(shift: Int) = (((rgb shr shift) and 255) * light).roundToInt() shl shift
        (255 shl 24) or shade(16) or shade(8) or shade(0)
    },width,32,Bitmap.Config.ARGB_8888)
}

private operator fun Pt.plus(o: Pt) = Pt(x+o.x, y+o.y, z+o.z)
private operator fun Pt.minus(o: Pt) = Pt(x-o.x, y-o.y, z-o.z)
private operator fun Pt.times(n: Double) = Pt(x*n, y*n, z*n)
private fun Pt.cross(o: Pt) = Pt(y*o.z-z*o.y, z*o.x-x*o.z, x*o.y-y*o.x)
private fun Pt.unit() = this * (1.0 / sqrt(x*x + y*y + z*z).coerceAtLeast(1e-10))
private fun Pt.vector() = Vector3(x.toFloat(), y.toFloat(), z.toFloat())

private val tiles = List(Swatch.entries.size * SHADES) { i ->
    val width = Swatch.entries.size * SHADES
    val a = (i + .07f) / width
    val b = (i + .93f) / width
    listOf(Vector2(a,0f),Vector2(b,0f),Vector2(b,1f),Vector2(a,1f))
}

private fun Swatch.mark() = tiles[ordinal*SHADES][0]

private class Parts(flat: Boolean = false) {
    private val points = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val uv = ArrayList<Vector2>()
    private val indices = ArrayList<Int>()
    // Unlit markers have no hard normal or UV seams: each corner needs only one vertex.
    private val shared = if (flat) IdentityHashMap<Pt,Int>() else null

    private fun face(color: Swatch, a: Pt, b: Pt, c: Pt, d: Pt) {
        fun triangles(i: Int, j: Int, k: Int, l: Int) {
            indices.add(i); indices.add(j); indices.add(k)
            indices.add(i); indices.add(k); indices.add(l)
        }
        if (shared != null) {
            fun vertex(p: Pt) = shared.getOrPut(p) {
                points.add(p.vector())
                normals.add(Vector3.UP)
                uv.add(color.mark())
                points.lastIndex
            }
            triangles(vertex(a),vertex(b),vertex(c),vertex(d))
        } else {
            val n = (b-a).cross(c-a).unit()
            val i = points.size
            points.add(a.vector()); points.add(b.vector()); points.add(c.vector()); points.add(d.vector())
            val normal = n.vector()
            repeat(4) { normals.add(normal) }
            // Wood grain runs through each light level, with warm key and weaker side fill.
            val key = max(0.0, .84*n.y + .36*n.z - .40*n.x)
            val level = (5-5*key-1.3*n.y-.9*n.z).roundToInt().coerceIn(0,SHADES-1)
            uv.addAll(tiles[color.ordinal*SHADES+level])
            triangles(i,i+1,i+2,i+3)
        }
    }

    private fun band(color: Swatch, bottom: Array<Pt>, top: Array<Pt>) {
        for (i in bottom.indices) {
            val j = (i+1) % bottom.size
            face(color, bottom[i], top[i], top[j], bottom[j])
        }
    }

    fun box(color: Swatch, x: Double, y: Double, z: Double, width: Double, height: Double, depth: Double) {
        val l = x-width/2; val r = x+width/2
        val back = z-depth/2; val front = z+depth/2
        fun layer(at: Double) = arrayOf(Pt(l,at,back), Pt(r,at,back), Pt(r,at,front), Pt(l,at,front))
        val a = layer(y-height/2); val b = layer(y+height/2)
        face(color, a[0], a[1], a[2], a[3])
        face(color, b[3], b[2], b[1], b[0])
        band(color, a, b)
    }

    fun oval(color: Swatch, p: Pt, rx: Double, ry: Double, rz: Double, sides: Int = 10, rings: Int = 6) {
        var lower = emptyArray<Pt>()
        for (j in 0..rings) {
            val t = PI*(j.toDouble()/rings-.5)
            val r = cos(t).coerceAtLeast(.001)
            val upper = Array(sides) { i ->
                val a = 2*PI*i/sides
                p + Pt(rx*r*cos(a), ry*sin(t), rz*r*sin(a))
            }
            if (j > 0) band(color, lower, upper)
            lower = upper
        }
    }

    fun rod(color: Swatch, a: Pt, b: Pt, radius: Double) {
        val axis = (b-a).unit()
        val u = axis.cross(if (abs(axis.y)<.95) Pt(0.0,1.0,0.0) else Pt(1.0,0.0,0.0)).unit()
        val v = u.cross(axis)
        val ring = Array(6) { i -> a + (u*cos(i*PI/3) + v*sin(i*PI/3))*radius }
        band(color, ring, Array(6) { ring[it] + (b-a) })
    }

    fun model(): MeshModel {
        check(points.isNotEmpty() && points.size == normals.size && points.size == uv.size)
        return MeshModel(positions = points, normals = normals, triangleIndices = indices, uv0 = uv)
    }
}

internal fun slideMesh() = MeshModel(
    positions = listOf(Vector3(-1.8f,1f,0f), Vector3(1.8f,1f,0f),
        Vector3(1.8f,3.025f,0f), Vector3(-1.8f,3.025f,0f)),
    normals = List(4) { Vector3(0f,0f,1f) },
    triangleIndices = listOf(0,1,2,0,2,3),
    uv0 = listOf(Vector2(0f,0f),Vector2(1f,0f),Vector2(1f,1f),Vector2(0f,1f))
)

internal fun roomMesh(room: Room): MeshModel = with(Parts()) {
    val end = Sight.eye(29,room).z + .54
    val depth = end + .4
    val mid = end-depth/2
    box(Swatch.BASE,0.0,-.19,mid,5.98,.26,depth+.08)
    box(Swatch.HONEY,0.0,-.085,mid,6.0,.035,depth+.09)
    box(Swatch.EARTH,0.0,-.043,mid,5.94,.078,depth)
    for (i in -7..7) {
        box(if (i%3==0) Swatch.BIRCH else Swatch.CREAM,i*.39,-.01,mid,.386,.02,depth-.04)
    }
    // Lacquered teaching wall, ribbed returns, brass reveal and twin panes of reeded glass.
    box(Swatch.SLATE,0.0,1.63,-.22,5.9,3.26,.22)
    box(Swatch.OAK,0.0,3.26,-.19,5.98,.085,.36)
    box(Swatch.BASE,0.0,2.0125,-.058,3.79,2.20,.096)
    box(Swatch.HONEY,0.0,.88,-.015,3.91,.064,.17)
    box(Swatch.BASE,0.0,.12,-.064,5.90,.22,.16)
    for (side in listOf(-1,1)) {
        for (i in 0..6) box(if (i%2==0) Swatch.HONEY else Swatch.OAK,
            side*(2.005+i*.137),1.70,-.074,.074,3.10,.104)
        box(Swatch.TEAL,side*2.91,1.19,.45,.082,2.38,1.12)
        box(Swatch.GLASS,side*2.91,1.43,.45,.102,1.45,.94)
        box(Swatch.SLATE,side*2.91,1.43,.45,.128,.05,.98)
        box(Swatch.HONEY,side*2.91,2.385,.45,.14,.072,1.14)
        box(Swatch.OAK,side*2.91,.70,.45,.19,.075,1.18)
        box(Swatch.SLATE,side*2.87,.018,mid,.059,.036,depth-.09)
        for (i in 0..6) box(Swatch.BIRCH,side*2.87,.041,1.60+i*(end-1.82)/6,.09,.02,.09)
    }
    box(Swatch.BASE,0.0,.011,1.0,3.45,.022,.38)
    for (r in 0..5) {
        val z = room.first+r*room.pitch
        val h = r*room.rise
        if (h > 0.0) {
            box(Swatch.OAK,0.0,h/2,z-.09,5.82,h,room.pitch-.005)
            box(Swatch.CREAM,0.0,h-.016,z-.09,5.84,.032,room.pitch-.005)
        }
        for (side in listOf(-1,1)) {
            box(Swatch.SLATE,side*2.61,h+.008,z,.16,.016,.41)
            for (tick in 0..r) box(Swatch.BIRCH,side*2.61,h+.018,z+(tick-r/2.0)*.056,.105,.006,.022)
        }
    }
    for (i in 0..29) desk(Sight.eye(i,room),i,room.heads)
    model()
}

private fun Parts.desk(p: Pt, i: Int, heads: Boolean) {
    val x = p.x; val h = p.y-1.2; val z = p.z
    box(Swatch.STONE,x,h+.005,z-.09,.705,.009,.645)
    for (side in listOf(-1,1)) {
        box(Swatch.SLATE,x+side*.277,h+.355,z-.289,.052,.705,.134)
        box(Swatch.SLATE,x+side*.19,h+.22,z+.025,.048,.435,.24)
    }
    box(Swatch.EARTH,x,h+.682,z-.298,.752,.063,.393)
    box(if (i%4==1) Swatch.BIRCH else Swatch.HONEY,x,h+.74,z-.298,.782,.062,.422)
    box(Swatch.TEAL,x,h+.455,z+.019,.457,.090,.32)
    box(Swatch.SLATE,x,h+.716,z+.196,.45,.459,.063)
    box(Swatch.TEAL,x,h+.86,z+.212,.476,.210,.083)
    box(Swatch.OAK,x,h+.967,z+.208,.452,.036,.076)
    if (i%3!=1) {
        box(Swatch.WHITE,x-.065,h+.784,z-.31,.297,.025,.206)
        box(Swatch.SKY,x-.15,h+.799,z-.31,.029,.008,.204)
        box(Swatch.GRAPHITE,x+.165,h+.782,z-.31,.022,.022,.199)
    }
    if (heads) {
        oval(if (i%3==0) Swatch.SKY else Swatch.GLASS,Pt(x,h+.83,z),.217,.248,.134,8)
        oval(Swatch.SKIN,Pt(x,p.y-.02,z),.103,.135,.101)
        oval(if (i%4==1) Swatch.EARTH else Swatch.GRAPHITE,Pt(x,p.y+.018,z+.025),.107,.104,.094)
    }
}

internal fun lecturerMesh(): MeshModel = with(Parts()) {
    box(Swatch.WHITE,0.0,.049,0.0,.045,.015,.34)
    for (side in listOf(-1,1)) {
        rod(Swatch.BASE,Pt(.079*side,.91,0.0),Pt(.119*side,.064,0.0),.085)
        box(Swatch.GRAPHITE,.116*side,.079,.039,.151,.102,.276)
        rod(Swatch.COAT,Pt(.157*side,1.355,0.0),Pt(.178*side,.979,.065),.064)
        oval(Swatch.SKIN,Pt(.174*side,.95,.07),.052,.086,.048)
    }
    box(Swatch.COAT,0.0,1.112,0.0,.339,.563,.208)
    oval(Swatch.COAT,Pt(0.0,1.349,0.0),.227,.143,.119)
    box(Swatch.WHITE,0.0,1.23,.11,.039,.418,.025)
    box(Swatch.AMBER,.079,1.316,.112,.075,.058,.026)
    oval(Swatch.SKIN,Pt(0.0,1.522,0.0),.061,.098,.062)
    oval(Swatch.SKIN,Pt(0.0,1.63,0.0),.108,.136,.102,14)
    oval(Swatch.GRAPHITE,Pt(0.0,1.70,-.021),.114,.077,.108,14)
    for (sign in listOf(-1,1)) oval(Swatch.BASE,Pt(.045*sign,1.637,.093),.012,.016,.01,6)
    model()
}

internal fun bestPositionMesh(): MeshModel = with(Parts(flat=true)) {
    box(Swatch.AMBER,0.0,.052,1.177,.11,.025,.107)
    model()
}

private fun trackMesh(counts: List<Int>): MeshModel = with(Parts(flat=true)) {
    val best = counts.minOrNull()
    for ((i,blocked) in counts.withIndex()) {
        val x = (i-30)*.05
        val ink = when {
            blocked==0 -> Swatch.MINT
            blocked==best -> Swatch.AMBER
            blocked<=5 -> Swatch.CORAL
            else -> Swatch.BRICK
        }
        box(ink,x,.033,1.0,.05,.015,.13+.009*min(17,blocked))
    }
    model()
}

private fun Pt.pin(room: Room) = if (room.heads) this+Pt(0.0,.165,0.0) else this
private val Hit.seatColor get() = if (covered>0) Swatch.CORAL else Swatch.MINT
private val Hit.rayColor get() = if (blocker == -2) Swatch.MINT else Swatch.CORAL

private fun seatMesh(s: Scene): MeshModel = with(Parts(flat=true)) {
    s.plan.hits.forEachIndexed { i, hit ->
        val p = Sight.eye(i,s.room)
        box(hit.seatColor,p.x,p.y-.347,p.z+.258,.374,.083,.018)
        oval(hit.seatColor,p.pin(s.room),.065,.065,.065,sides=5,rings=2)
    }
    model()
}

private fun selectedMesh(s: Scene): MeshModel = with(Parts(flat=true)) {
    val p = Sight.eye(s.seat,s.room)
    box(Swatch.AMBER,p.x,p.y-.221,p.z+.251,.54,.047,.079)
    box(Swatch.AMBER,p.x,p.y-.46,p.z-.074,.80,.065,.042)
    oval(Swatch.AMBER,p.pin(s.room)+Pt(0.0,.227,0.0),.06,.06,.06,6)
    val hit = s.plan.hits[s.seat]
    rod(hit.rayColor,p,hit.stop,.024)
    // Zero-area triangles hide the dot without changing the selected ray's index buffer.
    val radius = if (hit.blocker == -2) 0.0 else .053
    oval(hit.rayColor,hit.stop,radius,radius,radius,8)
    model()
}

private fun lineMesh(s: Scene): MeshModel = with(Parts(flat=true)) {
    s.plan.hits.forEachIndexed { i, hit -> rod(hit.rayColor,Sight.eye(i,s.room),hit.stop,.008) }
    model()
}

// Both layouts have fixed topology. Slot 0 always starts with POSITION.
// On a speaker move, seats need UV alone and rays need POSITION + UV together.
internal enum class OverlayStream(val colorSlot: Int) {
    SEATS(1), LINES(0);

    fun stride(slot: Int) = (if (slot==0) 12 else 0) + (if (slot==colorSlot) 8 else 32)

    inline fun update(newRoom: Boolean, send: (Int) -> Unit) {
        if (newRoom && this==SEATS) send(0)
        send(colorSlot)
    }

    fun write(slot: Int, model: MeshModel, out: ByteBuffer): Boolean {
        if (out.remaining() < stride(slot)*model.positions.size) return false
        out.order(ByteOrder.LITTLE_ENDIAN)
        val colors = if (slot==colorSlot) checkNotNull(model.uv0) else null
        val normals = if (slot!=colorSlot) checkNotNull(model.normals) else null
        for (i in model.positions.indices) {
            if (slot==0) model.positions[i].let { out.putFloat(it.x).putFloat(it.y).putFloat(it.z) }
            normals?.get(i)?.let {
                out.putFloat(it.x).putFloat(it.y).putFloat(it.z)
                // Flat markers use UP normals. Supply the tangent and opaque white vertex tint explicitly.
                out.putFloat(0f).putFloat(0f).putFloat(1f).putFloat(1f).putInt(-1)
            }
            colors?.get(i)?.let { out.putFloat(it.x).putFloat(it.y) }
        }
        return true
    }

    fun create(model: MeshModel, bounds: BoundingBox, name: String): MeshResource {
        val count = model.triangleIndices.size
        val fixedSlot = 1-colorSlot
        val normalOffset = if (fixedSlot==0) 12 else 0
        val descriptor = RawMeshDescriptorBuilder().use { b ->
            b.streamLayout(RawMeshStreamLayout(0,0,stride(0)))
                .streamLayout(RawMeshStreamLayout(1,0,stride(1)))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION,MeshVertexAttributeType.FLOAT3,false,0,0))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL,MeshVertexAttributeType.FLOAT3,false,normalOffset,fixedSlot))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.TANGENT,MeshVertexAttributeType.FLOAT4,false,normalOffset+12,fixedSlot))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0,MeshVertexAttributeType.FLOAT2,false,12*(1-colorSlot),colorSlot))
                .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR,MeshVertexAttributeType.UBYTE4,true,normalOffset+28,fixedSlot))
                .vertexCount(model.positions.size).indexCount(count).indexType(MeshIndexSizeType.UNSIGNED_INT)
                .boundingBox(bounds).isDynamic(true).addSubMesh(0,count,0,name,PrimitiveType.TRIANGLES).build()
        }
        return descriptor.use { desc ->
            RawMesh.create(desc).use { raw ->
                for (slot in 0..1) check(raw.populateVertexBuffer(slot) { write(slot,model,it) })
                check(raw.populateIndicesBuffer { out ->
                    out.order(ByteOrder.LITTLE_ENDIAN)
                    for (index in model.triangleIndices) out.putInt(index)
                    true
                })
                MeshResource.createWithRawMesh(raw,name)
            }
        }
    }
}

// Each seat occupies the same contiguous span. Copy only the changed attribute streams.
private fun MeshModel.recolor(s: Scene): MeshModel {
    val stride = positions.size/s.plan.hits.size
    val colors = ArrayList<Vector2>(positions.size)
    for (hit in s.plan.hits) {
        val uv = hit.seatColor.mark()
        repeat(stride) { colors.add(uv) }
    }
    return MeshModel(positions=positions,triangleIndices=triangleIndices,normals=normals,uv0=colors)
}

private fun MeshModel.adjustLines(old: Scene, s: Scene): MeshModel {
    var vertices: MutableList<Vector3>? = null
    var colors: MutableList<Vector2>? = null
    val stride = positions.size/s.plan.hits.size
    for (i in s.plan.hits.indices) {
        val hit = s.plan.hits[i]
        if (hit.stop == old.plan.hits[i].stop) continue
        if (vertices == null) {
            vertices = positions.toMutableList()
            colors = checkNotNull(uv0).toMutableList()
        }
        val line = Parts(flat=true).apply { rod(hit.rayColor,Sight.eye(i,s.room),hit.stop,.008) }.model()
        check(line.positions.size == stride)
        for (j in 0 until stride) {
            vertices[i*stride+j] = line.positions[j]
            colors!![i*stride+j] = hit.rayColor.mark()
        }
    }
    return if (vertices==null) this else MeshModel(positions=vertices,triangleIndices=triangleIndices,normals=normals,uv0=colors)
}

internal class OverlayMeshes private constructor(
    val track: MeshModel, val seats: MeshModel, val lines: MeshModel, val selected: MeshModel
) {
    constructor(s: Scene): this(trackMesh(s.plan.counts),seatMesh(s),lineMesh(s),selectedMesh(s))

    fun next(old: Scene, s: Scene): OverlayMeshes {
        if (old.room != s.room) return OverlayMeshes(s)
        if (old.plan === s.plan && old.seat==s.seat && old.rays==s.rays) return this
        val before = old.plan.hits
        val after = s.plan.hits
        val recolor = old.plan.blockedMask!=s.plan.blockedMask
        val focusChanged = old.focus.x!=s.focus.x || old.focus.y!=s.focus.y
        val highlight = old.seat!=s.seat || before[s.seat].stop!=after[s.seat].stop
        return OverlayMeshes(
            if (old.plan.counts==s.plan.counts) track else trackMesh(s.plan.counts),
            if (recolor) seats.recolor(s) else seats,
            when {
                !s.rays -> lines
                !old.rays || focusChanged -> lineMesh(s)
                before === after -> lines
                else -> lines.adjustLines(old,s)
            },
            if (highlight) selectedMesh(s) else selected,
        )
    }
}

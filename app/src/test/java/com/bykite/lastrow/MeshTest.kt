package com.bykite.lastrow

import com.pico.spatial.core.ecs.resource.MeshModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class MeshTest {
    private val start = Scene(Room(),Focus(),0,27,Sight.plan(Room(),Focus(),0),-18f,true)

    @Test fun selectingAnotherSeatReusesClassGeometry() {
        val base = OverlayMeshes(start)
        assertSame(base,base.next(start,start.copy(angle=69f)))
        for (i in 0..29) {
            val next = base.next(start,start.copy(seat=i))
            assertSame(base.track,next.track)
            assertSame(base.lines,next.lines)
            assertSame(base.seats,next.seats)
            assertTrue(next.selected.positions.size <= 128)
        }
    }

    @Test fun seatMarkersShareGeometryAndKeepSeparateColors() {
        val base=OverlayMeshes(start)
        val stride=base.seats.positions.size/30
        assertTrue(stride in 1..24)
        val clear=base.seats.uv0!![0]
        val blocked=base.seats.uv0!![27*stride]
        assertNotEquals(clear,blocked)
        for(cm in -150..150 step 5) {
            val s=start.copy(cm=cm,plan=Sight.plan(start.room,start.focus,cm))
            val mesh=base.next(start,s).seats
            assertSame(base.seats.positions,mesh.positions)
            mesh.uv0!!.forEachIndexed { i, uv ->
                assertEquals(if(s.plan.hits[i/stride].covered>0) blocked else clear,uv)
            }
        }
    }

    @Test fun singleRayStillFollowsSpeakerAndSeat() {
        val one = start.copy(rays=false)
        val layers = OverlayMeshes(one)
        assertEquals(OverlayMeshes(start).selected.positions,layers.selected.positions)
        val moved = one.copy(cm=-25,plan=Sight.plan(one.room,one.focus,-25))
        val updated = layers.next(one,moved)
        assertSame(layers.lines,updated.lines)
        assertNotEquals(layers.selected.positions,updated.selected.positions)
        assertSame(updated.selected,updated.next(moved,moved.copy(rays=true)).selected)
        assertNotEquals(updated.selected.positions,updated.next(moved,moved.copy(seat=25)).selected.positions)
    }

    @Test fun stopMarkerCollapsesOnlyWhenTheSelectedRayIsClear() {
        val base = OverlayMeshes(start)
        val seen = mutableSetOf<Boolean>()
        for (cm in -150..150 step 5) {
            val scene = start.copy(cm=cm,plan=Sight.plan(start.room,start.focus,cm))
            val hit = scene.plan.hits[scene.seat]
            val selected = base.next(start,scene).selected
            assertEquals(base.selected.triangleIndices,selected.triangleIndices)
            assertEquals(base.selected.positions.size,selected.positions.size)
            val clear = hit.blocker == -2
            seen.add(clear)
            val marker = selected.positions.takeLast(8*7)
            assertEquals(clear,marker.all {
                it.x==hit.stop.x.toFloat() && it.y==hit.stop.y.toFloat() && it.z==hit.stop.z.toFloat()
            })
        }
        assertEquals(setOf(true,false),seen)
    }

    @Test fun streamingKeepsEveryVertexAndOnlyRewritesChangingAttributes() {
        fun checkStream(stream: OverlayStream, first: MeshModel, next: MeshModel, newRoom: Boolean) {
            fun encode(slot: Int, mesh: MeshModel): ByteBuffer {
                val out = ByteBuffer.allocateDirect(stream.stride(slot)*mesh.positions.size)
                assertTrue(stream.write(slot,mesh,out))
                assertEquals(out.capacity(),out.position())
                out.flip()
                return out.order(ByteOrder.LITTLE_ENDIAN)
            }
            val buffers = Array(2) { encode(it,first) }
            val slots = mutableListOf<Int>()
            stream.update(newRoom) { slot ->
                slots.add(slot)
                buffers[slot] = encode(slot,next)
            }
            assertEquals(if (newRoom && stream==OverlayStream.SEATS) 2 else 1,slots.size)
            for (i in next.positions.indices) {
                val pos = next.positions[i]
                assertEquals(pos.x,buffers[0].float,0f)
                assertEquals(pos.y,buffers[0].float,0f)
                assertEquals(pos.z,buffers[0].float,0f)
                val normal = next.normals!![i]
                val n = buffers[if (stream==OverlayStream.SEATS) 0 else 1]
                assertEquals(normal.x,n.float,0f)
                assertEquals(normal.y,n.float,0f)
                assertEquals(normal.z,n.float,0f)
                assertEquals(0f,n.float,0f)
                assertEquals(0f,n.float,0f)
                assertEquals(1f,n.float,0f)
                assertEquals(1f,n.float,0f)
                assertEquals(-1,n.int)
                val uv = next.uv0!![i]
                val color = buffers[if (stream==OverlayStream.SEATS) 1 else 0]
                assertEquals(uv.x,color.float,0f)
                assertEquals(uv.y,color.float,0f)
            }
            assertEquals(first.triangleIndices,next.triangleIndices)
            assertFalse(stream.write(0,next,ByteBuffer.allocate(1)))
        }
        val base = OverlayMeshes(start)
        for (room in listOf(start.room,Room(2.5,.8,.2,true))) {
            val scene = start.copy(room=room,cm=-25,plan=Sight.plan(room,start.focus,-25))
            val next = base.next(start,scene)
            checkStream(OverlayStream.SEATS,base.seats,next.seats,room!=start.room)
            checkStream(OverlayStream.LINES,base.lines,next.lines,room!=start.room)
            checkStream(OverlayStream.LINES,base.selected,next.selected,room!=start.room)
        }
    }

    @Test fun incrementalAndFreshMeshesAgreeAtEveryStation() {
        var previous = start
        var layers = OverlayMeshes(start)
        fun advance(s: Scene) {
            val updated = layers.next(previous,s)
            val fresh = OverlayMeshes(s)
            fun compare(expected: MeshModel, actual: MeshModel) {
                MeshModel.validateOrThrow(actual)
                assertEquals(expected.positions,actual.positions)
                assertEquals(expected.uv0,actual.uv0)
                assertEquals(expected.triangleIndices,actual.triangleIndices)
            }
            if (previous.room == s.room) {
                assertSame(layers.seats.positions,updated.seats.positions)
                if (previous.focus == s.focus) assertSame(layers.track,updated.track)
            }
            compare(fresh.track,updated.track)
            compare(fresh.seats,updated.seats)
            compare(fresh.selected,updated.selected)
            if (s.rays) compare(fresh.lines,updated.lines)
            previous = s
            layers = updated
        }
        for (room in listOf(Room(),Room(2.5,.8,.2,true))) {
            val focus = if (room.heads) Focus(.49,1.71,.13,.034) else Focus()
            for (cm in -150..150 step 5) {
                advance(start.copy(room=room,focus=focus,cm=cm,plan=Sight.plan(room,focus,cm)))
            }
            advance(previous.copy(rays=false))
            advance(previous.copy(cm=0,plan=Sight.plan(room,focus,0)))
            advance(previous.copy(rays=true))
        }
    }
}

package com.bykite.lastrow

import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    @Test fun openingDoesNotGiveAwayTheAnswer() {
        val s=Session()
        assertFalse(s.rays)
        assertTrue(s.readFirst)
        assertTrue(s.copy(angle=69f,rays=true).readFirst)
        assertFalse(s.move(-25).readFirst)
        assertFalse(s.copy(seat=25).readFirst)
        assertFalse(s.copy(lift=true).readFirst)
        assertFalse(s.select(1).readFirst)
        assertTrue(s.move(-70).reset().readFirst)
        assertTrue(Session.read(s.copy(rays=true).encode(),false).rays)
    }

    @Test fun nominalPerspectiveAndNewObstructions() {
        val center = Sight.eye(27,Room())
        assertEquals(0.0, screenPoint(center,0.0,2.0125).first,1e-9)
        assertEquals(0.0, screenPoint(center,0.0,2.0125).second,1e-9)
        val near = screenPoint(Sight.eye(2,Room()),1.8,2.0125).first
        assertTrue(near > screenPoint(center,1.8,2.0125).first)
        for (room in listOf(Room(2.5,.8),Room(5.0,1.3,.2))) for(i in 0..29) {
            for (x in listOf(-1.8,1.8)) for (y in listOf(1.0,3.025)) {
                val (u,v)=screenPoint(Sight.eye(i,room),x,y)
                assertTrue(kotlin.math.abs(u)<.5 && kotlin.math.abs(v)<.5)
            }
        }
        val base=Session().solve()
        val next=Session().move(-25).solve()
        assertEquals(listOf(1,6,10,11,15,20,25),next.newlyBlocked(base))
        assertEquals(emptyList<Int>(),Session().move(-70).solve().newlyBlocked(base))
    }

    @Test fun story() {
        val opening = Session()
        val moved = opening.move(-25)
        assertEquals(51, opening.solve().hits[27].covered)
        assertEquals(0, moved.solve().hits[27].covered)
        assertEquals(10, moved.solve().hits.count { it.covered > 0 })
        val restored = moved.move(moved.solve().bestCm)
        assertEquals(27, restored.seat)
        assertEquals(0, restored.solve().hits.sumOf { it.covered })
        assertEquals(0, opening.copy(lift=true).solve().hits.sumOf { it.covered })
    }

    @Test fun actionsAreBounded() {
        assertEquals(-150, Session().move(-180).cm)
        assertEquals(15, Session().move(14).cm)
        assertEquals(150, Session().move(200).cm)
        for (x in listOf(0.0,1.0)) for (y in listOf(0.0,1.0)) {
            val s = Session().select(3).mark(x,y)
            s.solve()
            assertTrue(kotlin.math.abs(s.focus.x) <= 1.8-s.focus.w/2 + 1e-6)
            assertTrue(s.focus.y-s.focus.h/2 >= 1.0-1e-6)
            assertTrue(s.focus.y+s.focus.h/2 <= 3.025+1e-6)
        }
    }

    @Test fun restoreAndInvalidSettings() {
        val s = Session().select(3).mark(.45,.9).move(25).copy(seat=12,room=Room(3.0,1.1,.14,true))
        assertEquals(s,Session.read(s.encode(), true))
        assertEquals(Session(),Session.read(s.encode(), false))
        for (bad in listOf("","v1;a",s.encode().replace("1.1","NaN"),s.encode().replace("3.0","999.0"))) {
            assertEquals(Session(),Session.read(bad,true))
        }
    }

    @Test fun portraitAndLetterbox() {
        val s=Session().select(3)
        assertNull(s.markImage(.12,.6,9,16))
        assertNull(s.markImage(.5,.12,4,1))
        val portrait=s.markImage(.35,.5,9,16)!!.focus
        assertTrue(portrait.x-portrait.w/2 >= -2.025*9/32-1e-9)
        val wide=s.markImage(.5,.72,4,1)!!.focus
        assertTrue(wide.y-wide.h/2 >= 2.0125-.45-1e-9)
        assertNull(s.markImage(.5,.5,1,8000))
    }

    @Test fun trackMatchesAllCellsAndClampsDrag() {
        assertEquals(-70,trackCm(139f,502))
        for(i in 0..60) for(offset in listOf(.01f,.5f,.99f)) {
            assertEquals(5*i-150,trackCm((i+offset)*502/61,502))
        }
        assertEquals(-150,trackCm(-10f,502))
        assertEquals(150,trackCm(502f,502))
        assertEquals(150,trackCm(520f,502))
    }

    @Test fun resetLeavesImportedMarkOnPicture() {
        val wide=Session().select(3).markImage(.21,.5,6,1)!!.move(100)
        val reset=wide.reset()
        assertEquals(Session().copy(marked=wide.marked),reset)
        assertEquals(wide.focus,reset.select(3).focus)
    }

    @Test fun lessonKeepsSeatAndResetsPosition() {
        val old=Session().move(55).copy(lift=true,seat=5)
        assertEquals(5, old.select(1).seat)
        assertEquals(0, old.select(1).cm)
        assertEquals(Focus(-.42,1.52,.055,.055),old.select(1).focus)
        assertEquals(Focus(.49,1.71,.13,.034),old.select(2).focus)
    }
}

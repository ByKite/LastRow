package com.bykite.lastrow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class SightPerfTest {
    @Test fun draggingBackThroughTheSamePositionsReusesPlansWithoutChangingAnySeat() {
        val cache = Sight.Cache()
        val room = Room(heads = true)
        val focus = Focus()
        val positions = (-150..150 step 5).associateWith { cache.plan(room,focus,it) }
        for ((cm,plan) in positions.entries.reversed()) {
            assertSame(plan,cache.plan(room.copy(),focus.copy(),cm))
            plan.hits.forEachIndexed { i,hit ->
                assertEquals(hit.covered>0,plan.blockedMask and (1 shl i)!=0)
            }
            assertEquals(plan.counts[(cm+150)/5],Integer.bitCount(plan.blockedMask))
        }
        cache.plan(room,focus.copy(y=2.2),0)
        assertNotSame(positions[0],cache.plan(room,focus,0))
    }

    @Test fun movingReusesOneTableButResolvesDistanceTiesAgain() {
        val cache = Sight.Cache()
        val room = Room()
        val focus = Focus()
        val start = cache.plan(room, focus, 0)
        assertEquals(-70, start.bestCm)
        assertEquals(70, cache.plan(room, focus, 25).bestCm)
        for (cm in -150..150 step 5) {
            val moved = cache.plan(room.copy(), focus.copy(), cm)
            assertSame(start.counts, moved.counts)
            assertEquals(Sight.plan(room, focus, cm), moved)
        }
        assertThrows(IllegalArgumentException::class.java) { cache.plan(room, focus, 1) }
        assertThrows(IllegalArgumentException::class.java) { cache.plan(room, focus.copy(h = 0.0), 0) }
        assertSame(start.counts, cache.plan(room, focus, 0).counts)
        assertEquals(51, start.hits[27].covered)
    }

    @Test fun roomAndFocusChangesReplaceThePreviousTable() {
        val cache = Sight.Cache()
        val first = cache.plan(Room(), Focus(), 0)
        for (room in listOf(Room(heads = true), Room(rise = 0.14, heads = true), Room())) {
            for (focus in listOf(Focus(), Focus(-0.42, 1.52, 0.055, 0.055), Focus(0.49, 1.71, 0.13, 0.034))) {
                for (cm in -150..150 step 5) {
                    assertEquals(Sight.plan(room, focus, cm), cache.plan(room, focus, cm))
                }
            }
        }
        val restored = cache.plan(Room(), Focus(), 0)
        assertNotSame(first.counts, restored.counts)
        assertEquals(first, restored)
    }
}

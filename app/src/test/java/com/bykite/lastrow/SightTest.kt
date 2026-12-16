package com.bykite.lastrow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SightTest {
    @Test fun defaultPositionsAndRaisedFocus() {
        val room = Room()
        val focus = Focus()
        val middle = Sight.plan(room, focus, 0)
        val left = Sight.plan(room, focus, -25)
        val clear = Sight.plan(room, focus, -70)

        assertEquals(30, middle.hits.size)
        assertEquals(61, middle.counts.size)
        assertEquals(middle.counts, left.counts)
        assertEquals(middle.counts, clear.counts)
        for ((cm, plan, expected) in listOf(
            Triple(0, middle, 12), Triple(-25, left, 10), Triple(-70, clear, 0)
        )) {
            assertEquals(expected, plan.counts[(cm + 150) / 5])
            assertEquals(expected, plan.hits.count { it.covered > 0 })
            assertEquals(-70, plan.bestCm)
        }
        assertEquals(51, middle.hits[27].covered)
        assertEquals(-1, middle.hits[27].blocker)
        assertEquals(Hit(0, Pt(0.0, 1.65, 0.0), -2), left.hits[27])
        assertEquals(14, left.hits[26].covered)
        assertEquals(-2, left.hits[26].blocker)
        assertEquals(70, Sight.plan(room, focus, 25).bestCm)

        val raised = Sight.plan(room, Focus(y = 2.2), 0)
        assertEquals(0, raised.counts[30])
        assertEquals(0, raised.bestCm)
    }

    @Test fun onlyEarlierRowsBlockAndNearestPlaneWins() {
        val room = Room(heads = true)
        val plan = Sight.plan(room, Focus(), 0)
        val front = plan.hits[2]
        assertEquals(-1, front.blocker)
        assertEquals(1.0, front.stop.z, 0.0)
        assertEquals(1.65 - 0.45 / 3.5, front.stop.y, 1e-12)

        // 第 27 席的中心线同时穿过第 22、17 席和讲者。
        val back = plan.hits[27]
        assertEquals(22, back.blocker)
        assertEquals(51, back.covered)
        assertEquals(7.5, back.stop.z, 0.0)
        assertEquals(1.2 + 0.45 / 8.5, back.stop.y, 1e-12)
        assertEquals(5, plan.counts.minOrNull())
        assertEquals(-70, plan.bestCm)

        val away = Sight.plan(room, Focus(), -70)
        assertEquals(-2, away.hits[2].blocker)
        assertEquals(back, away.hits[27])
    }

    @Test fun cornersAndCenterMissTheMinusSign() {
        val room = Room()
        val focus = Focus(w = 0.8)
        fun blockerAt(x: Double, y: Double) =
            Sight.plan(room, Focus(x, y, 0.001, 0.001), -20).hits[27].blocker

        for (x in listOf(-0.4, 0.4)) for (y in listOf(1.633, 1.667)) {
            assertEquals(-2, blockerAt(x, y))
        }
        assertEquals(-2, blockerAt(0.0, 1.65))
        assertEquals(-1, blockerAt(-0.2, 1.65))
        assertEquals(Hit(12, Pt(0.0, 1.65, 0.0), -2), Sight.plan(room, focus, -20).hits[27])
    }

    @Test fun noClearPositionBreaksSeatTieBySamplesBeforeDistance() {
        val focus = Focus(y = 1.6, w = 3.3)
        val edge = Sight.plan(Room(), focus, 150)
        val better = Sight.plan(Room(), focus, 145)
        assertEquals(14, edge.counts.minOrNull())
        assertEquals(14, edge.counts[60])
        assertEquals(14, edge.counts[59])
        assertEquals(49, edge.hits.sumOf { it.covered })
        assertEquals(42, better.hits.sumOf { it.covered })
        assertEquals(145, edge.bestCm)
    }

    @Test fun inclusiveRoomScreenAndPositionLimits() {
        val low = Room(first = 2.5, pitch = 0.8)
        val high = Room(first = 5.0, pitch = 1.3, rise = 0.2)
        assertEquals(Pt(-1.88, 1.2, 2.5), Sight.eye(0, low))
        assertEquals(Pt(1.88, 2.2, 11.5), Sight.eye(29, high))

        val screen = Focus(y = 2.0125, w = 3.6, h = 2.025)
        val plan = Sight.plan(Room(), screen, -150)
        assertEquals(24, plan.counts.first())
        assertEquals(24, plan.counts.last())
        assertEquals(-150, plan.bestCm)
    }

    @Test fun rejectsInvalidGeometryAndOffGridPositions() {
        for (i in listOf(-1, 30)) {
            assertThrows(IllegalArgumentException::class.java) { Sight.eye(i, Room()) }
        }
        for (room in listOf(Room(first = 2.49), Room(pitch = 1.31), Room(rise = -0.01),
            Room(first = Double.NaN), Room(pitch = Double.POSITIVE_INFINITY))) {
            assertThrows(IllegalArgumentException::class.java) { Sight.plan(room, Focus(), 0) }
        }
        for (focus in listOf(Focus(x = Double.NaN), Focus(y = Double.NEGATIVE_INFINITY),
            Focus(w = Double.NaN), Focus(h = Double.POSITIVE_INFINITY), Focus(w = 0.0),
            Focus(h = -0.01), Focus(x = 1.721), Focus(y = 1.016), Focus(y = 3.009))) {
            assertThrows(IllegalArgumentException::class.java) { Sight.plan(Room(), focus, 0) }
        }
        for (cm in listOf(-155, 1, 155)) {
            assertThrows(IllegalArgumentException::class.java) { Sight.plan(Room(), Focus(), cm) }
        }
    }
}

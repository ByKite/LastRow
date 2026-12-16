package com.bykite.lastrow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BenchmarkTest {
    private fun seat(i: Int, room: Room): Pt {
        val row = i / 5
        return Pt((i % 5 - 2) * 0.94, 1.2 + row * room.rise, room.first + row * room.pitch)
    }

    // Project each silhouette once onto the board. All subsequent checks are 2D.
    private class Shadow(eye: Pt, val id: Int, p: Pt) {
        val z = p.z
        private val scale = eye.z / (eye.z - p.z)
        private val cx = eye.x + (p.x - eye.x) * scale
        private val cy = eye.y + (p.y - eye.y) * scale
        private val rx = (if (id == -1) 0.108 else 0.103) * scale
        private val ry = (if (id == -1) 0.136 else 0.135) * scale

        fun covers(x: Double, y: Double): Boolean {
            val dx = abs(x - cx)
            val dy = y - cy
            if (id == -1 && dy >= -1.63 * scale &&
                ((dx <= 0.061 * scale && dy <= -0.08 * scale) ||
                 (dx <= 0.23 * scale && dy <= -0.14 * scale))) return true
            return dx <= rx && dy * dy / (ry * ry) + dx * dx / (rx * rx) <= 1.0
        }
    }

    private val board = listOf(-1.8 to 1.0, -1.8 to 3.025, 1.8 to 1.0, 1.8 to 3.025, 0.0 to 2.0125)

    @Test fun compareProjectionAndClassroomSearch() {
        val rooms = listOf(Room(), Room(heads = true), Room(rise = 0.14, heads = true))
        val targets = listOf(Focus(), Focus(-0.42, 1.52, 0.055, 0.055), Focus(0.49, 1.71, 0.13, 0.034))
        val positions = (-150..150 step 5).toList()
        var samples = 0
        var obstructed = 0
        var missed = 0
        var coarseOnly = 0
        var denseOnly = 0
        var nineError = 0.0
        var nineDisagreements = 0
        var nineRecommendations = 0
        var totalDiff = 0.0
        var maxDiff = 0.0
        for (room in rooms) for (f in targets) {
            val plans = positions.map { Sight.plan(room, f, it) }
            val counts = IntArray(61)
            val totals = IntArray(61)
            val nineCounts = IntArray(61)
            val nineTotals = IntArray(61)
            var missesAtZero = 0
            for ((index, cm) in positions.withIndex()) for (i in 0..29) {
                val key = "$room $f cm=$cm seat=$i"
                val eye = seat(i, room)
                val shadows = mutableListOf<Shadow>()
                if (room.heads) for (j in (i / 5 * 5 - 1) downTo 0) {
                    val p = seat(j, room)
                    shadows.add(Shadow(eye, j, p.copy(y = p.y - 0.02)))
                }
                shadows.add(Shadow(eye, -1, Pt(cm / 100.0, 1.63, 1.0)))
                fun front(x: Double, y: Double) = shadows.firstOrNull { it.covers(x, y) }
                var covered = 0
                for (a in -8..8) for (b in -1..1) {
                    if (front(f.x + a * f.w / 16, f.y + b * f.h / 2) != null) covered++
                }
                var nine = 0
                for (a in -1..1) for (b in -1..1) {
                    if (front(f.x + a * f.w / 2, f.y + b * f.h / 2) != null) nine++
                }
                if (nine > 0) nineCounts[index]++
                nineTotals[index] += nine
                if ((nine > 0) != (covered > 0)) nineDisagreements++
                val hit = plans[index].hits[i]
                assertEquals(key, covered, hit.covered)
                val first = front(f.x, f.y)
                assertEquals(key, first?.id ?: -2, hit.blocker)
                val z = first?.z ?: 0.0
                assertEquals(key, z, hit.stop.z, 1e-9)
                assertEquals(key, f.x + (eye.x - f.x) * z / eye.z, hit.stop.x, 1e-9)
                assertEquals(key, f.y + (eye.y - f.y) * z / eye.z, hit.stop.y, 1e-9)

                val fiveClear = board.none { (x, y) -> front(x, y) != null }
                if (covered > 0) {
                    counts[index]++
                    totals[index] += covered
                    obstructed++
                    if (fiveClear) {
                        missed++
                        if (cm == 0) missesAtZero++
                    }
                }
                if (i == 27 && (cm == 0 || cm == -70) && room == Room() && f == Focus()) {
                    assertTrue(fiveClear)
                    assertEquals(if (cm == 0) 51 else 0, covered)
                    System.out.println("R6C3 cm=$cm board clear=5/5 target covered=$covered/51")
                }
                var dense = 0
                for (a in -32..32) for (b in -8..8) {
                    if (front(f.x + a * f.w / 65, f.y + b * f.h / 17) != null) dense++
                }
                val diff = abs(covered / 51.0 - dense / 1105.0)
                nineError += abs(nine / 9.0 - dense / 1105.0)
                totalDiff += diff
                maxDiff = maxOf(maxDiff, diff)
                if (covered > 0 && dense == 0) coarseOnly++
                if (covered == 0 && dense > 0) denseOnly++
                samples++
            }
            for ((index, cm) in positions.withIndex()) {
                val best = positions.indices.minWith(compareBy<Int>(
                    { counts[it] }, { totals[it] }, { abs(positions[it] - cm) }, { positions[it] }
                ))
                val bestNine = positions.indices.minWith(compareBy<Int>(
                    { nineCounts[it] }, { nineTotals[it] }, { abs(positions[it] - cm) }, { positions[it] }
                ))
                if (bestNine != best) nineRecommendations++
                assertEquals("$room $f cm=$cm", counts.toList(), plans[index].counts)
                assertEquals("$room $f cm=$cm", positions[best], plans[index].bestCm)
            }
            val bestCm = plans[30].bestCm
            val after = counts[positions.indexOf(bestCm)]
            System.out.println("$room $f cm=0 blocked=${counts[30]} cm=-25 blocked=${counts[25]} " +
                "bestCm=$bestCm blocked=$after fiveClearButBlockedAtZero=$missesAtZero")
            if (room == Room() && f == Focus()) {
                assertEquals(listOf(12, 10, -70, 0, 12), listOf(counts[30], counts[25], bestCm, after, missesAtZero))
            }
        }
        System.out.println("samples=$samples blocked=$obstructed fiveClearButBlocked=$missed " +
            "gridOnly=$coarseOnly denseOnly=$denseOnly meanAbsDiffPP=${100 * totalDiff / samples} maxDiffPP=${100 * maxDiff}")
        System.out.println("nineClassChanges=$nineDisagreements ninePositionChanges=$nineRecommendations " +
            "nineMeanAbsDiffPP=${100 * nineError / samples}")
        assertEquals(0, nineDisagreements)
        assertEquals(0, nineRecommendations)
        assertTrue(totalDiff < nineError)
        assertEquals(16470, samples)
        assertEquals(3018, obstructed)
        assertEquals(1751, missed)
        assertTrue(totalDiff / samples < 0.003 && maxDiff < 0.28)
    }
}

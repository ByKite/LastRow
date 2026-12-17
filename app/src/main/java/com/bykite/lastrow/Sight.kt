package com.bykite.lastrow

import kotlin.math.abs

data class Pt(val x: Double, val y: Double, val z: Double)
data class Focus(val x: Double = 0.0, val y: Double = 1.65, val w: Double = 0.16, val h: Double = 0.034)
data class Room(val first: Double = 3.5, val pitch: Double = 1.0, val rise: Double = 0.0, val heads: Boolean = false)
data class Hit(val covered: Int, val stop: Pt, val blocker: Int)
data class Plan(val hits: List<Hit>, val counts: List<Int>, val bestCm: Int) {
    // Each bit corresponds to one of the 30 seat buttons, including edge obstructions.
    val blockedMask = hits.foldIndexed(0) { index, mask, hit ->
        if (hit.covered > 0) mask or (1 shl index) else mask
    }
}

object Sight {
    private const val CLEAR = -2
    private const val TEACHER = -1
    private fun cmAt(index: Int) = index * 5 - 150
    private val teacherX = DoubleArray(61) { cmAt(it) / 100.0 }

    fun eye(i: Int, room: Room): Pt {
        require(i in 0..29)
        require(room.first in 2.5..5.0 && room.pitch in 0.8..1.3 && room.rise in 0.0..0.2)
        val row = i / 5
        return Pt((i % 5 - 2) * 0.94, 1.2 + row * room.rise, room.first + row * room.pitch)
    }

    private fun inEllipse(dx: Double, dy: Double, rx: Double, ry: Double): Boolean {
        val u = dx / rx
        val v = dy / ry
        return u * u + v * v <= 1.0
    }

    private fun teacherBlocks(dx: Double, y: Double): Boolean =
        dx <= 0.23 && y >= 0.0 && (y <= 1.49 || (dx <= 0.061 && y <= 1.55) ||
            inEllipse(dx, y - 1.63, 0.108, 0.136))

    private fun nearestHead(eyes: Array<Pt>, i: Int, x: Double, y: Double): Int {
        val eye = eyes[i]
        // 从紧邻的前排向幕面查找，所有学生都比讲者近。
        for (j in (i / 5 * 5 - 1) downTo 0) {
            val head = eyes[j]
            val t = head.z / eye.z
            val dx = x + (eye.x - x) * t - head.x
            val dy = y + (eye.y - y) * t - (head.y - 0.02)
            if (inEllipse(dx, dy, 0.103, 0.135)) return j
        }
        return CLEAR
    }

    fun plan(room: Room, focus: Focus, cm: Int): Plan = Cache().plan(room, focus, cm)

    class Cache {
        private var last: Table? = null

        fun plan(room: Room, focus: Focus, cm: Int): Plan {
            require(cm in -150..150 && cm % 5 == 0)
            val table = last?.takeIf { it.room == room && it.focus == focus }
                ?: compute(room, focus).also { last = it }
            return table.at((cm + 150) / 5)
        }
    }

    private class Table(
        val room: Room, val focus: Focus, val eyes: Array<Pt>,
        val covered: Array<ByteArray>, val blockers: Array<ByteArray>,
        val counts: List<Int>, val candidates: List<Int>
    ) {
        // Only visited positions in the current room and focus are retained.
        private val plans = arrayOfNulls<Plan>(teacherX.size)

        fun at(current: Int): Plan = plans[current] ?: resolve(current).also { plans[current] = it }

        private fun resolve(current: Int): Plan {
            val hits = List(eyes.size) { i ->
                val eye = eyes[i]
                val blocker = blockers[i][current].toInt()
                val z = when (blocker) {
                    CLEAR -> 0.0
                    TEACHER -> 1.0
                    else -> eyes[blocker].z
                }
                val t = z / eye.z
                val stop = Pt(focus.x + (eye.x - focus.x) * t, focus.y + (eye.y - focus.y) * t, z)
                Hit(covered[i][current].toInt(), stop, blocker)
            }
            // 候选位置按从左到右排列，距离相同时保留左侧。
            return Plan(hits, counts, cmAt(candidates.minBy { abs(it - current) }))
        }
    }

    private fun compute(room: Room, focus: Focus): Table {
        require(focus.w > 0.0 && focus.h > 0.0)
        require(abs(focus.x) <= 1.8 - focus.w / 2)
        require(focus.y in (1.0 + focus.h / 2)..(3.025 - focus.h / 2))
        val eyes = Array(30) { eye(it, room) }
        val counts = IntArray(teacherX.size)
        val totals = IntArray(teacherX.size)
        val covered = Array(eyes.size) { ByteArray(teacherX.size) }
        val blockers = Array(eyes.size) { ByteArray(teacherX.size) { CLEAR.toByte() } }

        for (i in eyes.indices) {
            val eye = eyes[i]
            val rowHits = covered[i]
            for (row in -1..1) {
                val y = focus.y + row * focus.h / 2
                val atY = y + (eye.y - y) / eye.z
                for (col in -8..8) {
                    val x = focus.x + col * focus.w / 16
                    val atX = x + (eye.x - x) / eye.z
                    val head = if (room.heads) nearestHead(eyes, i, x, y) else CLEAR
                    // 同一条视线与前排及 z=1 平面的交点可复用于全部站位。
                    for (k in teacherX.indices) {
                        if (head != CLEAR || teacherBlocks(abs(atX - teacherX[k]), atY)) {
                            rowHits[k]++
                            if (row == 0 && col == 0) {
                                blockers[i][k] = (if (head != CLEAR) head else TEACHER).toByte()
                            }
                        }
                    }
                }
            }
            for (k in rowHits.indices) {
                if (rowHits[k] > 0) counts[k]++
                totals[k] += rowHits[k]
            }
        }
        val best = counts.indices.minWith(compareBy<Int>({ counts[it] }, { totals[it] }))
        val candidates = counts.indices.filter { counts[it] == counts[best] && totals[it] == totals[best] }
        return Table(room, focus, eyes, covered, blockers, counts.toList(), candidates)
    }
}

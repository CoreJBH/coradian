package com.corejbh.coradian.graph

import kotlin.math.sqrt

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float) = Vec2(x * scalar, y * scalar)
    fun length(): Float = sqrt(x * x + y * y)

    companion object {
        val ZERO = Vec2(0f, 0f)
    }
}

/**
 * A small, deterministic force-directed layout for the graph view.
 *
 * Nodes repel each other (Coulomb), linked nodes pull together (a spring with a
 * rest length derived from the canvas area), and everything is pulled gently
 * toward the centre. Starting positions are a circle with a seeded jitter, so
 * the same vault always settles into the same picture: opening the graph twice
 * does not reshuffle what the user learned the first time.
 *
 * The simulation is O(n² · iterations), which is nothing for a notes vault and
 * is run off the main thread; there is no need for a quadtree at this size.
 */
object ForceLayout {

    fun compute(
        ids: List<String>,
        edges: List<Pair<String, String>>,
        width: Float,
        height: Float,
        seed: Long = 20261208L,
        iterations: Int = 320
    ): Map<String, Vec2> {
        if (ids.isEmpty()) return emptyMap()
        val w = width.coerceAtLeast(1f)
        val h = height.coerceAtLeast(1f)
        val n = ids.size
        if (n == 1) return mapOf(ids[0] to Vec2(w / 2f, h / 2f))

        val indexOf = HashMap<String, Int>(n * 2)
        ids.forEachIndexed { index, id -> indexOf[id] = index }

        val random = java.util.Random(seed)
        val radius = minOf(w, h) * 0.32f
        val positions = Array(n) { i ->
            val angle = (2.0 * Math.PI * i / n).toFloat()
            Vec2(
                w / 2f + kotlin.math.cos(angle) * radius + (random.nextFloat() - 0.5f) * 8f,
                h / 2f + kotlin.math.sin(angle) * radius + (random.nextFloat() - 0.5f) * 8f
            )
        }

        val springPairs = edges.mapNotNull { (a, b) ->
            val ia = indexOf[a] ?: return@mapNotNull null
            val ib = indexOf[b] ?: return@mapNotNull null
            if (ia == ib) null else ia to ib
        }.distinct()

        val area = w * h
        val k = sqrt(area / n) * 0.55f
        val restLength = k * 0.85f
        val center = Vec2(w / 2f, h / 2f)
        val padding = 18f

        repeat(iterations.coerceAtLeast(1)) { iteration ->
            val displacement = Array(n) { Vec2.ZERO }

            for (i in 0 until n) {
                for (j in i + 1 until n) {
                    var dx = positions[i].x - positions[j].x
                    var dy = positions[i].y - positions[j].y
                    var distanceSquared = dx * dx + dy * dy
                    if (distanceSquared < 0.01f) {
                        dx = (random.nextFloat() - 0.5f) * 0.4f
                        dy = (random.nextFloat() - 0.5f) * 0.4f
                        distanceSquared = dx * dx + dy * dy + 0.01f
                    }
                    val distance = sqrt(distanceSquared)
                    val force = (k * k) / distance
                    val ux = dx / distance
                    val uy = dy / distance
                    val push = Vec2(ux * force, uy * force)
                    displacement[i] += push
                    displacement[j] -= push
                }
            }

            springPairs.forEach { (i, j) ->
                val dx = positions[j].x - positions[i].x
                val dy = positions[j].y - positions[i].y
                val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
                val force = (distance - restLength) * 0.5f
                val ux = dx / distance
                val uy = dy / distance
                val pull = Vec2(ux * force, uy * force)
                displacement[i] += pull
                displacement[j] -= pull
            }

            // Cooling: early iterations are free to move far, later ones settle.
            val cooling = 0.95f - 0.55f * (iteration.toFloat() / iterations.coerceAtLeast(1))
            for (i in 0 until n) {
                displacement[i] += (center - positions[i]) * 0.012f
                val magnitude = displacement[i].length()
                val capped = if (magnitude > 30f) displacement[i] * (30f / magnitude) else displacement[i]
                positions[i] = positions[i] + capped * cooling
                positions[i] = Vec2(
                    positions[i].x.coerceIn(padding, w - padding),
                    positions[i].y.coerceIn(padding, h - padding)
                )
            }
        }

        return ids.withIndex().associate { (index, id) -> id to positions[index] }
    }
}

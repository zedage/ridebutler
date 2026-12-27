package io.github.zedage.routecompanion.core

/** Binary heap of (cost, node, tag) without objects. Outdated entries are skipped by the caller. */
internal class NodeQueue {
    private var costs = DoubleArray(1024)
    private var nodes = IntArray(1024)
    private var tags = FloatArray(1024)
    private var size = 0

    var cost = 0.0
        private set
    var node = 0
        private set
    var tag = 0f
        private set

    fun clear() {
        size = 0
    }

    fun push(cost: Double, node: Int, tag: Float = 0f) {
        if (size == costs.size) {
            costs = costs.copyOf(size * 2)
            nodes = nodes.copyOf(size * 2)
            tags = tags.copyOf(size * 2)
        }
        var i = size++
        while (i > 0) {
            val p = (i - 1) / 2
            if (costs[p] <= cost) break
            move(p, i)
            i = p
        }
        costs[i] = cost
        nodes[i] = node
        tags[i] = tag
    }

    /** Takes the cheapest entry into [cost], [node] and [tag]. */
    fun pop(): Boolean {
        if (size == 0) return false
        cost = costs[0]
        node = nodes[0]
        tag = tags[0]
        size--
        val c = costs[size]
        var i = 0
        while (true) {
            var child = 2 * i + 1
            if (child >= size) break
            if (child + 1 < size && costs[child + 1] < costs[child]) child++
            if (costs[child] >= c) break
            move(child, i)
            i = child
        }
        move(size, i)
        return true
    }

    private fun move(a: Int, b: Int) {
        costs[b] = costs[a]
        nodes[b] = nodes[a]
        tags[b] = tags[a]
    }
}

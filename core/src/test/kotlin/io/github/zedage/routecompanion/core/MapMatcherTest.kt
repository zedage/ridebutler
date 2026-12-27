package io.github.zedage.routecompanion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapMatcherTest {
    @Test
    fun `parallel road is not taken for the route`() {
        val net = Net().node("a", 0, 0).node("b", 3000, 0).node("c", 6000, 0).node("p", 0, 18).node("q", 6000, 18)
            .road("a", "b", "c").road("p", "q")
        val graph = net.graph()
        // Edges 0 and 1 are the route, edge 2 lies 18 m beside it
        val matched = MapMatcher(graph).match(net.track("a", "b", "c"))
        assertEquals(setOf(0, 1), matched.rides.map { it.edge }.toSet())
        assertTrue(matched.gaps.isEmpty())
        assertEquals(3000.0, matched.visits.single().routeM, 60.0)
    }

    @Test
    fun `sparse track in bends`() {
        val net = Net().node("a", 0, 0).node("b", 500, 300).node("c", 1000, 0).node("d", 1500, 300).node("e", 2000, 0)
            .road("a", "b", "c", "d", "e")
        val matched = MapMatcher(net.graph()).match(net.track("a", "b", "c", "d", "e", step = 1000.0))
        assertEquals(setOf(0, 1, 2, 3), matched.rides.map { it.edge }.toSet())
        assertTrue(matched.gaps.isEmpty())
    }

    @Test
    fun `missing road is reported as a gap and matching goes on behind it`() {
        val net = Net().node("a", 0, 0).node("b", 3000, 0).node("c", 5000, 0).node("d", 8000, 0)
            .road("a", "b").road("c", "d")
        val matched = MapMatcher(net.graph()).match(net.track("a", "b", "c", "d"))
        val gap = matched.gaps.single()
        assertEquals(3000.0, gap.fromM, 100.0)
        assertEquals(5000.0, gap.toM, 100.0)
        assertEquals(setOf(0, 1), matched.rides.map { it.edge }.toSet())
    }

    @Test
    fun `track far from every road`() {
        val net = Net().node("a", 0, 0).node("b", 3000, 0).node("x", 0, 5000).node("y", 3000, 5000).road("a", "b")
        val matched = MapMatcher(net.graph()).match(net.track("x", "y"))
        assertTrue(matched.visits.isEmpty() && matched.rides.isEmpty())
        assertEquals(1, matched.gaps.size)
    }
}

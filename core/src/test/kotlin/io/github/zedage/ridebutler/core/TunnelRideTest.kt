package io.github.zedage.ridebutler.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TunnelRideTest {
    private val track = Net().node("a", 0, 0).node("b", 9000, 0).track("a", "b", noise = 0.0)
    private val tunnels = listOf(Tunnel(1000.0, 3000.0))
    private val ride = TunnelRide()

    /** Rides to a route metre with 20 m/s, one position each second. The last one is at second 0. */
    private fun rideTo(m: Double, speed: Double = 20.0, reported: Boolean = true) {
        ride.reset()
        for (s in -5..0) ride.measured(track, m + s * speed, if (reported) speed else null, ms(s.toDouble()))
    }

    private fun ms(seconds: Double) = 100_000 + (seconds * 1000).toLong()
    private fun guess(seconds: Double) = ride.guess(track, tunnels, ms(seconds))?.routeM

    @Test
    fun `goes on at the last speed and waits at the end`() {
        rideTo(980.0)
        assertNull(guess(1.0), "one missing position is normal")
        assertEquals(1040.0, guess(3.0)!!, 0.1)
        assertEquals(1980.0, guess(50.0)!!, 0.1)
        assertEquals(3000.0, guess(110.0)!!, 0.1)
        assertEquals(3000.0, guess(1000.0)!!, 0.1)
        assertEquals(20.0, ride.guess(track, tunnels, ms(50.0))!!.speedMs, 0.1)
        assertEquals(0.0, ride.guess(track, tunnels, ms(110.0))!!.speedMs, 0.0)
    }

    @Test
    fun `speed comes from the way if the phone does not report it`() {
        rideTo(980.0, reported = false)
        assertEquals(1180.0, guess(10.0)!!, 0.5)
    }

    @Test
    fun `GPS lost far from a tunnel stops the arrow`() {
        rideTo(700.0)
        assertNull(guess(10.0))
        rideTo(5000.0)
        assertNull(guess(10.0))
    }

    @Test
    fun `a measured position wins, in the tunnel and behind it`() {
        rideTo(980.0)
        assertEquals(1380.0, guess(20.0)!!, 0.1)
        // Traffic jam: less far than guessed, and standing
        ride.measured(track, 1200.0, 0.0, ms(21.0))
        assertNull(guess(21.0))
        assertNull(guess(40.0))
        // Faster than guessed: already outside
        ride.measured(track, 3100.0, 25.0, ms(60.0))
        assertNull(guess(70.0))
    }

    @Test
    fun `vague positions do not count until some time after the end`() {
        rideTo(980.0)
        fun vague(accuracy: Double, seconds: Double) = ride.isTooVague(track, tunnels, accuracy, ms(seconds))
        assertFalse(vague(20.0, 5.0))
        assertTrue(vague(80.0, 5.0))
        assertTrue(vague(80.0, 110.0))
        assertFalse(vague(80.0, 140.0))
        rideTo(5000.0)
        assertFalse(vague(80.0, 5.0))
    }

    @Test
    fun `another line or a break starts anew`() {
        rideTo(980.0)
        val other = Net().node("a", 0, 0).node("b", 9000, 0).track("a", "b")
        assertNull(ride.guess(other, tunnels, ms(10.0)))
        ride.reset()
        assertNull(guess(10.0))
    }
}

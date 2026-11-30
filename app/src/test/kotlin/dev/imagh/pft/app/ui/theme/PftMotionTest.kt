package dev.imagh.pft.app.ui.theme

import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Rect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI

/** The motion tokens and the SwiftUI-style spring conversion (plan §3.3, UI-10). Pure JVM. */
class PftMotionTest {
    private val tolerance = 0.5f

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L

        // With the threshold the full-screen travel settles in ~1,020 ms (the spring is 600 ms; settling to half a
        // pixel from ~2,400 px is the rest); without it, ~1,420 ms.
        const val MAX_SETTLE_MILLIS = 1_100L
    }

    @Test
    fun `iosSpring converts a smooth 450ms no-bounce spring to stiffness 194_9 and critical damping`() {
        val spec = iosSpring<Float>(450, 0f)
        assertEquals(194.9f, spec.stiffness, tolerance)
        assertEquals(1f, spec.dampingRatio, 0f)
    }

    @Test
    fun `iosSpring maps bounce to a damping ratio of one minus bounce`() {
        val spec = iosSpring<Float>(500, 0.25f)
        assertEquals(0.75f, spec.dampingRatio, 1e-6f)
        assertEquals(157.9f, spec.stiffness, tolerance)
    }

    @Test
    fun `iosSpring stiffness is the angular frequency squared with mass 1`() {
        val seconds = 0.3f
        val omega = (2 * PI / seconds).toFloat()
        assertEquals(omega * omega, iosSpring<Float>(300, 0.1f).stiffness, 0.01f)
    }

    @Test
    fun `iosSpring rejects a negative bounce`() {
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(300, -0.01f) }
    }

    @Test
    fun `iosSpring rejects a bounce of 1 or more`() {
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(300, 1f) }
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(300, 1.5f) }
    }

    @Test
    fun `iosSpring rejects a duration of zero or less`() {
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(0, 0f) }
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(-100, 0f) }
    }

    @Test
    fun `iosSpring rejects a NaN bounce`() {
        assertThrows(IllegalArgumentException::class.java) { iosSpring<Float>(300, Float.NaN) }
    }

    @Test
    fun `the four tokens equal their specified stiffness and damping`() {
        assertEquals(438.6f, PftMotion.snappy.stiffness, tolerance)
        assertEquals(0.90f, PftMotion.snappy.dampingRatio, 1e-6f)

        assertEquals(194.9f, PftMotion.smooth.stiffness, tolerance)
        assertEquals(1.00f, PftMotion.smooth.dampingRatio, 1e-6f)

        assertEquals(109.7f, PftMotion.gentle.stiffness, tolerance)
        assertEquals(1.00f, PftMotion.gentle.dampingRatio, 1e-6f)

        assertEquals(157.9f, PftMotion.bouncy.stiffness, tolerance)
        assertEquals(0.75f, PftMotion.bouncy.dampingRatio, 1e-6f)
    }

    @Test
    fun `smoothOffset is the smooth spring for slide transitions`() {
        assertEquals(PftMotion.smooth.stiffness, PftMotion.smoothOffset.stiffness, 1e-3f)
        assertEquals(PftMotion.smooth.dampingRatio, PftMotion.smoothOffset.dampingRatio, 0f)
    }

    @Test
    fun `gentleBounds is the gentle spring for a shared element's bounds`() {
        assertEquals(PftMotion.gentle.stiffness, PftMotion.gentleBounds.stiffness, 1e-3f)
        assertEquals(PftMotion.gentle.dampingRatio, PftMotion.gentleBounds.dampingRatio, 0f)
    }

    @Test
    fun `a shared element's bounds settle in about a second at most, in both directions`() {
        // Without a visibility threshold a spring over Rect settles to ~0.01 px, an invisible tail that held the
        // overlay and the transition open for about 1.5 s on the emulator (the spring itself is 0.6 s).
        val spec = PftMotion.gentleBounds.vectorize(Rect.VectorConverter)
        val screen = Rect.VectorConverter.convertToVector(Rect(0f, 0f, 1080f, 2400f))
        val fab = Rect.VectorConverter.convertToVector(Rect(930f, 1890f, 1000f, 1950f))
        val zero = Rect.VectorConverter.convertToVector(Rect.Zero)

        val growing = spec.getDurationNanos(fab, screen, zero) / NANOS_PER_MILLI
        val shrinking = spec.getDurationNanos(screen, fab, zero) / NANOS_PER_MILLI

        assertTrue(growing < MAX_SETTLE_MILLIS, "growing took $growing ms")
        assertTrue(shrinking < MAX_SETTLE_MILLIS, "shrinking took $shrinking ms")
    }

    @Test
    fun `the pressed scale is 0_97`() {
        assertEquals(0.97f, PftMotion.PRESSED_SCALE, 0f)
    }
}

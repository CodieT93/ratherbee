package com.codie.ratherbee.service

import com.codie.ratherbee.map.LatLngPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteStepperTest {

    @Test
    fun `looping route walks back to waypoint 0 instead of skipping to 1`() {
        // Points ~11.1m apart along equator; p2 -> p0 is ~22.2m
        val p0 = LatLngPoint(0.0, 0.0)
        val p1 = LatLngPoint(0.0, 0.0001)
        val p2 = LatLngPoint(0.0, 0.0002)
        val stepper = RouteStepper(listOf(p0, p1, p2), speedMps = 20f, loop = true)

        assertEquals(p1, stepper.step())
        assertEquals(p2, stepper.step())

        // Step 3 walks 20m west toward p0 (not straight to p1)
        val returning = stepper.step()
        assertEquals(270f, stepper.bearing, 0.1f)
        assertTrue(returning.lng > 0.0 && returning.lng < p2.lng)

        // Step 4 finishes the return leg at p0
        assertEquals(p0, stepper.step())
        // Step 5 heads east to p1 again
        assertEquals(p1, stepper.step())
        assertFalse(stepper.finished)
    }

    @Test
    fun `non-looping route stops at final waypoint with zero speed`() {
        val p0 = LatLngPoint(0.0, 0.0)
        val p1 = LatLngPoint(0.0, 0.0001)
        val stepper = RouteStepper(listOf(p0, p1), speedMps = 20f, loop = false)

        val end = stepper.step()
        assertEquals(p1, end)
        assertTrue(stepper.finished)
        assertEquals(0f, stepper.speed, 0.001f)
        // Subsequent steps hold at p1
        assertEquals(p1, stepper.step())
    }
}

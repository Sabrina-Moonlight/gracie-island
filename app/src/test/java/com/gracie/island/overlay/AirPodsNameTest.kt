package com.gracie.island.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [isAirPodsName]. */
class AirPodsNameTest {

    @Test
    fun recognisesAirPodsByName() {
        assertTrue(isAirPodsName("AirPods Pro de Gracie"))
        assertTrue(isAirPodsName("airpods"))
        assertFalse(isAirPodsName("Galaxy Buds"))
        assertFalse(isAirPodsName(null))
    }
}

package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertTrue

class GeruestTest {
    @Test
    fun titelNenntDieVersionAusDemKern() {
        assertTrue(fenstertitel().startsWith("Rohrpost "))
        assertTrue(fenstertitel().length > "Rohrpost ".length)
    }
}

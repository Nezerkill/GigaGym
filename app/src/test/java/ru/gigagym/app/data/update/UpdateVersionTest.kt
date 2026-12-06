package ru.gigagym.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateVersionTest {
    @Test
    fun `parses v-prefixed and short versions`() {
        assertEquals(listOf(1, 1), parseVersion("v1.1"))
        assertEquals(listOf(1, 1, 0), parseVersion("1.1.0"))
        assertEquals(listOf(2), parseVersion("v2"))
    }

    @Test
    fun `rejects prerelease suffixes and malformed tags`() {
        assertNull(parseVersion("v1.1-beta"))
        assertNull(parseVersion(""))
        assertNull(parseVersion("v1..2"))
        assertNull(parseVersion("v1.2.3.4"))
    }

    @Test
    fun `compares padded components`() {
        assertEquals(1, compareVersions("v1.1", "1.0"))
        assertEquals(0, compareVersions("1.1.0", "v1.1"))
        assertEquals(-1, compareVersions("1.0", "v1.0.1"))
        assertNull(compareVersions("v1.1-beta", "1.0"))
    }
}

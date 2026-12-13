package com.monitum.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectFoundationTest {
    @Test
    fun productIdentity_isConfigured() {
        assertEquals("com.monitum.app", BuildConfig.APPLICATION_ID)
        assertEquals(8, BuildConfig.VERSION_CODE)
        assertEquals("1.7.1", BuildConfig.VERSION_NAME)
    }
}

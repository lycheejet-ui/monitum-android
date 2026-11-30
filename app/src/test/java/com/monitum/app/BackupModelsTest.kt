package com.monitum.app

import com.monitum.app.data.backup.BackupGroup
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BackupModelsTest {
    @Test
    fun computePayloadChecksum_isDeterministicAndDetectsChanges() {
        val g = BackupGroup("g1", "待开庭", 0xFF1E3A5FL, "gavel", 0, true, 100L, 100L)
        val p1 = BackupPayload(listOf(g), emptyList(), emptyList(), emptyList())
        val p2 = BackupPayload(listOf(g.copy(name = "已结案")), emptyList(), emptyList(), emptyList())

        val h1a = BackupManager.computePayloadChecksum(p1)
        val h1b = BackupManager.computePayloadChecksum(p1)
        val h2 = BackupManager.computePayloadChecksum(p2)

        assertEquals(64, h1a.length)
        assertEquals(h1a, h1b)
        assertNotEquals(h1a, h2)
    }
}

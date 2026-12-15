package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Test

class Migration15to16Test {

    @Test
    fun `migration versions match 15 and 16`() {
        assertEquals(15, AppDatabase.MIGRATION_15_16.startVersion)
        assertEquals(16, AppDatabase.MIGRATION_15_16.endVersion)
    }
}

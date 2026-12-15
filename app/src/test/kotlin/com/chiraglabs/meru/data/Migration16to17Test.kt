package com.chiraglabs.meru.data

import org.junit.Assert.assertEquals
import org.junit.Test

class Migration16to17Test {

    @Test
    fun `migration versions chain 15 to 17 without gaps`() {
        assertEquals(15, AppDatabase.MIGRATION_15_16.startVersion)
        assertEquals(16, AppDatabase.MIGRATION_15_16.endVersion)
        assertEquals(16, AppDatabase.MIGRATION_16_17.startVersion)
        assertEquals(17, AppDatabase.MIGRATION_16_17.endVersion)
    }
}

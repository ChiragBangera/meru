package com.chiraglabs.meru.backup

import com.chiraglabs.meru.ui.settings.backupSummary
import com.chiraglabs.meru.ui.theme.InkSaffron
import com.chiraglabs.meru.ui.theme.colorSchemeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AutoBackupTest {
    @Test
    fun `file names sort by time and pruning keeps the newest`() {
        assertEquals("meru-backup-2026-10-20-0312.json", AutoBackup.fileName(LocalDateTime.of(2026, 10, 20, 3, 12)))
        val names = (1..16).map { AutoBackup.fileName(LocalDateTime.of(2026, 10, it, 3, 0)) } + listOf("notes.txt", "old_export_1.json")
        val gone = AutoBackup.toPrune(names, keep = 14)
        assertEquals(listOf(AutoBackup.fileName(LocalDateTime.of(2026, 10, 2, 3, 0)), AutoBackup.fileName(LocalDateTime.of(2026, 10, 1, 3, 0))), gone)
        assertTrue(AutoBackup.toPrune(listOf("notes.txt"), keep = 1).isEmpty())
    }

    @Test
    fun `copies from before the rename are kept or tidied by their time`() {
        // Ten nights under the old name, then four as Meru: the newest five stay, whatever their name.
        val old = (1..10).map { "sadhana-backup-2026-10-%02d-0300.json".format(it) }
        val new = (11..14).map { AutoBackup.fileName(LocalDateTime.of(2026, 10, it, 3, 0)) }
        val gone = AutoBackup.toPrune(new + old, keep = 5)
        assertEquals((9 downTo 1).map { "sadhana-backup-2026-10-%02d-0300.json".format(it) }, gone)
    }

    @Test
    fun `backup row says what is set up`() {
        val today = LocalDate.of(2026, 10, 20)
        val at = LocalDateTime.of(2026, 10, 20, 3, 12).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("Not set up · keep nightly copies in a folder you pick", backupSummary(BackupState(), false, today))
        assertEquals("Automatic · last copy today, 3:12 am", backupSummary(BackupState(auto = true, folder = "x", lastAt = at), false, today))
        assertEquals("Automatic · first copy tonight", backupSummary(BackupState(auto = true, folder = "x"), false, today))
        assertEquals("Off · last copy today, 3:12 am", backupSummary(BackupState(auto = false, folder = "x", lastAt = at), false, today))
        assertTrue(backupSummary(BackupState(auto = true, folder = "x", failures = 2), false, today).startsWith("Didn’t save"))
    }

    @Test
    fun `the one theme is Ink and Saffron`() {
        assertEquals(InkSaffron.Paper, colorSchemeFor(false).background)
        assertEquals(InkSaffron.Ink, colorSchemeFor(false).primary)
        assertEquals(InkSaffron.PaperDark, colorSchemeFor(true).background)
    }
}

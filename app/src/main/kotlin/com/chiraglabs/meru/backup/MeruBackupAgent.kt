package com.chiraglabs.meru.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor

/**
 * Android device backup, only when "Include in Android device backup" is on
 * (board Backup). Off, it hands Android nothing, so the default stays the
 * local-only promise. On, Android's own rules file says what goes (the
 * database and settings) and Android encrypts it.
 */
class MeruBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        if (!BackupPrefs(this).deviceBackup()) return
        super.onFullBackup(data)
    }

    // Full backup only (fullBackupOnly="true"); the key-value path is unused.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}

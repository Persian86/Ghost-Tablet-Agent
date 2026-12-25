package com.adam.ghosttablet

import android.content.pm.PackageInstaller
import org.junit.Assert.*
import org.junit.Test

class AppUpdaterTest {
    @Test fun aSafetyBlockIsToldApartFromABadFile() {
        assertTrue(AppUpdater.isBlocked(PackageInstaller.STATUS_FAILURE_ABORTED,
            "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed for file:///data/app/x.tmp"))
        assertTrue(AppUpdater.isBlocked(PackageInstaller.STATUS_FAILURE_BLOCKED, null))
        assertFalse(AppUpdater.isBlocked(PackageInstaller.STATUS_FAILURE_CONFLICT, "INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
        assertFalse(AppUpdater.isBlocked(PackageInstaller.STATUS_FAILURE_INVALID, null))
    }
}

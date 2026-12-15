package com.devrana.gpsscanner.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun comparesBuildTagAgainstVersionCode() {
        assertTrue(AppUpdater.isRemoteNewer("vtsim-build-2", "1.0.1", 1))
        assertTrue(AppUpdater.isRemoteNewer("build-2", "1.0.1", 1))
        assertFalse(AppUpdater.isRemoteNewer("vtsim-build-2", "1.0.2", 2))
        assertFalse(AppUpdater.isRemoteNewer("build-1", "1.0.2", 2))
    }

    @Test
    fun comparesSemverTagsCorrectly() {
        assertTrue(AppUpdater.isRemoteNewer("v1.0.1", "1.0.0", 1))
        assertTrue(AppUpdater.isRemoteNewer("v1.1.0", "1.0.9", 9))
        assertFalse(AppUpdater.isRemoteNewer("v1.0.0", "1.0.0", 1))
        assertFalse(AppUpdater.isRemoteNewer("v1.0.0", "1.0.1", 2))
    }
}

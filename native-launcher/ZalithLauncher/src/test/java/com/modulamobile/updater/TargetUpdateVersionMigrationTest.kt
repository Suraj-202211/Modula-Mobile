package com.modulamobile.updater

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.modulamobile.ui.update.UpdateViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetUpdateVersionMigrationTest {

    private val longKey = longPreferencesKey(UpdateViewModel.TARGET_UPDATE_VERSION_PREF_NAME)
    private val legacyIntKey = intPreferencesKey(UpdateViewModel.TARGET_UPDATE_VERSION_PREF_NAME)
    private val unexpectedStringKey = stringPreferencesKey(UpdateViewModel.TARGET_UPDATE_VERSION_PREF_NAME)

    @Test
    fun existingIntValueMigratesToLongWithoutClassCastException() {
        val prefs = mutablePreferencesOf(legacyIntKey to 42)

        // Reading via helper converts Int -> Long safely
        assertEquals(42L, UpdateViewModel.readTargetUpdateVersion(prefs))

        // Migration replaces the stored Int representation with Long
        val migrated = UpdateViewModel.migrateTargetUpdateVersion(prefs, longKey)
        assertEquals(42L, migrated)

        val storedValue = prefs.asMap()
            .entries
            .firstOrNull { it.key.name == UpdateViewModel.TARGET_UPDATE_VERSION_PREF_NAME }
            ?.value
        assertTrue("Expected stored value to be Long after migration, got ${storedValue?.javaClass}", storedValue is Long)
        assertEquals(42L, prefs[longKey])
    }

    @Test
    fun existingLongValueRemainsUnchangedIncludingAboveIntMax() {
        val highVersion = (1L shl 32) or 7L
        val prefs = mutablePreferencesOf(longKey to highVersion)

        assertEquals(highVersion, UpdateViewModel.readTargetUpdateVersion(prefs))
        assertEquals(highVersion, UpdateViewModel.migrateTargetUpdateVersion(prefs, longKey))
        assertEquals(highVersion, prefs[longKey])
    }

    @Test
    fun missingPreferenceReturnsDefaultZero() {
        val prefs = mutablePreferencesOf()

        assertEquals(0L, UpdateViewModel.readTargetUpdateVersion(prefs))
        assertEquals(0L, UpdateViewModel.migrateTargetUpdateVersion(prefs, longKey))
        assertEquals(null, prefs[longKey])
    }

    @Test
    fun unexpectedStoredTypeFailsSafeToZeroWithoutClassCastException() {
        val prefs = mutablePreferencesOf(unexpectedStringKey to "not-a-number")

        assertEquals(0L, UpdateViewModel.readTargetUpdateVersion(prefs))
        assertEquals(0L, UpdateViewModel.migrateTargetUpdateVersion(prefs, longKey))
    }
}

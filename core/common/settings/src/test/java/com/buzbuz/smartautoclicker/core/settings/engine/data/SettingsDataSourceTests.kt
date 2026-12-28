/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.buzbuz.smartautoclicker.core.settings.engine.data

import android.content.Context
import android.os.Build

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.settings.engine.SettingsRepositoryImpl
import com.buzbuz.smartautoclicker.core.settings.engine.data.ScenarioSortSettingsDataSource

import io.mockk.every
import io.mockk.mockk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class SettingsDataSourceTests {

    private lateinit var context: Context
    private lateinit var dataSource: SettingsDataSource

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dataSource = SettingsDataSource(context, Dispatchers.IO)
    }

    @After
    fun tearDown() {
        File(context.filesDir, "datastore").deleteRecursively()
    }

    @Test
    fun showOnLockScreen_defaultValue() = runTest {
        assertFalse(dataSource.showOnLockScreen().first())
    }

    @Test
    fun toggleShowOnLockScreen_notImpactedByInputBlock() = runTest {
        assertFalse(isImpactedByInputBlock())

        dataSource.toggleShowOnLockScreen()

        assertTrue(dataSource.showOnLockScreen().first())
    }

    @Test
    fun toggleShowOnLockScreen_twice() = runTest {
        dataSource.toggleShowOnLockScreen()
        dataSource.toggleShowOnLockScreen()

        assertFalse(dataSource.showOnLockScreen().first())
    }

    @Test
    fun autoAccessibility_defaultFalse() = runTest {
        assertFalse(dataSource.isAutoAccessibilityEnabled().first())
    }

    @Test
    fun toggleAutoAccessibility_twice() = runTest {
        dataSource.toggleAutoAccessibility()
        assertTrue(dataSource.isAutoAccessibilityEnabled().first())

        dataSource.toggleAutoAccessibility()
        assertFalse(dataSource.isAutoAccessibilityEnabled().first())
    }

    @Test
    fun forceEntireScreen_defaultFalseOnApi29() = runTest {
        assertFalse(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    fun toggleForceEntireScreen_onApi29() = runTest {
        dataSource.toggleForceEntireScreenCapture()

        assertTrue(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun forceEntireScreen_defaultTrueOnApi35() = runTest {
        assertTrue(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun toggleForceEntireScreen_fromDefaultTrueOnApi35() = runTest {
        dataSource.toggleForceEntireScreenCapture()

        assertFalse(dataSource.isEntireScreenCaptureForced().first())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun repositoryInitialForceEntireScreen_isTrueOnApi35() {
        val mockDataSource: SettingsDataSource = mockk(relaxed = true)
        val mockSortDataSource: ScenarioSortSettingsDataSource = mockk()
        every { mockDataSource.isLegacyActionUiEnabled() } returns emptyFlow()
        every { mockDataSource.isLegacyNotificationUiEnabled() } returns emptyFlow()
        every { mockDataSource.isEntireScreenCaptureForced() } returns emptyFlow()
        every { mockDataSource.isFilterScenarioUiEnabled() } returns emptyFlow()
        every { mockDataSource.isInputBlockWorkaroundEnabled() } returns emptyFlow()
        every { mockDataSource.showOnLockScreen() } returns emptyFlow()
        every { mockDataSource.isAutoAccessibilityEnabled() } returns emptyFlow()
        every { mockSortDataSource.getSortConfig() } returns emptyFlow()

        val repository = SettingsRepositoryImpl(
            ioDispatcher = UnconfinedTestDispatcher(),
            dataSource = mockDataSource,
            scenarioSortSettingsDatasource = mockSortDataSource,
        )

        assertTrue(repository.isEntireScreenCaptureForced())
    }
}

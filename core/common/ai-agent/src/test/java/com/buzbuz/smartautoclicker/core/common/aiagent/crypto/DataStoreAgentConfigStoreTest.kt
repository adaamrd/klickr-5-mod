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
package com.buzbuz.smartautoclicker.core.common.aiagent.crypto

import android.content.Context
import android.os.Build

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.base.PreferencesDataStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.routine.DefaultRoutineJsonCodec

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class DataStoreAgentConfigStoreTest {

    private lateinit var context: Context
    private lateinit var store: DataStoreAgentConfigStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val dataStore = PreferencesDataStore(
            context = context,
            dispatcher = Dispatchers.IO,
            fileName = "ai_agent_settings_test_${UUID.randomUUID()}",
        )
        store = DataStoreAgentConfigStore(dataStore, DefaultRoutineJsonCodec())
    }

    @After
    fun tearDown() {
        File(context.filesDir, "datastore").deleteRecursively()
    }

    @Test
    fun defaults_matchContract() = runTest {
        val config = store.getConfig()

        assertEquals(AiProviderType.GEMINI, config.providerType)
        assertEquals(AiProviderType.GEMINI.defaultBaseUrl, config.baseUrl)
        assertEquals(AiProviderType.GEMINI.defaultModelName, config.modelName)
        assertEquals(AiAgentDefaults.DEFAULT_MAX_STEPS, config.maxSteps)
        assertFalse(config.bridgeEnabled)
        assertEquals(AiAgentDefaults.DEFAULT_BRIDGE_PORT, config.bridgePort)
        assertTrue(config.routines.isEmpty())
    }

    @Test
    fun updateMaxSteps_andBridgePort_clampToAllowedRanges() = runTest {
        store.updateMaxSteps(0)
        assertEquals(AiAgentDefaults.MIN_MAX_STEPS, store.getConfig().maxSteps)

        store.updateMaxSteps(999)
        assertEquals(AiAgentDefaults.MAX_MAX_STEPS, store.getConfig().maxSteps)

        store.updateBridgePort(80)
        assertEquals(AiAgentDefaults.MIN_BRIDGE_PORT, store.getConfig().bridgePort)

        store.updateBridgePort(70_000)
        assertEquals(AiAgentDefaults.MAX_BRIDGE_PORT, store.getConfig().bridgePort)

        store.updateBridgeEnabled(true)
        assertTrue(store.getConfig().bridgeEnabled)
    }

    @Test
    fun updateProvider_defaultsWhenBlankAndAllowsCustomOverrides() = runTest {
        store.updateProvider(AiProviderType.LOCAL_TERMUX)
        var config = store.getConfig()
        assertEquals(AiProviderType.LOCAL_TERMUX, config.providerType)
        assertEquals(AiProviderType.LOCAL_TERMUX.defaultBaseUrl, config.baseUrl)
        assertEquals(AiProviderType.LOCAL_TERMUX.defaultModelName, config.modelName)

        store.updateProvider(
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://custom.example.com/v1",
            modelName = "custom-vision",
        )
        config = store.getConfig()
        assertEquals(AiProviderType.OPENAI_COMPATIBLE, config.providerType)
        assertEquals("https://custom.example.com/v1", config.baseUrl)
        assertEquals("custom-vision", config.modelName)

        store.updateBaseUrl("   ")
        store.updateModelName("")
        config = store.getConfig()
        assertEquals(AiProviderType.OPENAI_COMPATIBLE.defaultBaseUrl, config.baseUrl)
        assertEquals(AiProviderType.OPENAI_COMPATIBLE.defaultModelName, config.modelName)
    }

    @Test
    fun routines_saveUpdateReplaceAndDeletePersist() = runTest {
        val routine1 = OfflineUiRoutine(
            id = "r1",
            name = "Open Settings",
            steps = listOf(OfflineRoutineStep.TapText("Settings")),
        )
        val routine2 = OfflineUiRoutine(
            id = "r2",
            name = "Go Home",
            steps = listOf(OfflineRoutineStep.Home),
        )

        store.saveRoutine(routine1)
        store.saveRoutine(routine2)
        assertEquals(listOf(routine1, routine2), store.getConfig().routines)

        val updated1 = routine1.copy(name = "Open System Settings")
        store.saveRoutine(updated1)
        assertEquals(listOf(updated1, routine2), store.getConfig().routines)

        store.deleteRoutine("r1")
        assertEquals(listOf(routine2), store.getConfig().routines)

        store.replaceRoutines(listOf(routine1))
        assertEquals(listOf(routine1), store.getConfig().routines)
    }
}

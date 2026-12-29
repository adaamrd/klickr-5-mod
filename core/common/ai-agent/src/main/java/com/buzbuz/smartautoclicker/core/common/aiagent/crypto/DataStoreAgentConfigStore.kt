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
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

import com.buzbuz.smartautoclicker.core.base.PreferencesDataStore
import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dedicated DataStore (`ai_agent_settings`) for non-secret AI agent settings and saved offline routines.
 * API keys and loopback Bearer tokens are strictly excluded and stored only in [KeystoreAgentSecretVault].
 */
@Singleton
class DataStoreAgentConfigStore internal constructor(
    private val dataStore: PreferencesDataStore,
    private val routineCodec: RoutineJsonCodec,
) : AgentConfigStore {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
        routineCodec: RoutineJsonCodec,
    ) : this(
        dataStore = PreferencesDataStore(
            context = context,
            dispatcher = ioDispatcher,
            fileName = PREFERENCES_FILE_NAME,
        ),
        routineCodec = routineCodec,
    )

    override val config: Flow<AiAgentConfig> =
        dataStore.data.map { prefs -> prefs.toAiAgentConfig() }

    override suspend fun getConfig(): AiAgentConfig = config.first()

    override suspend fun updateProvider(
        providerType: AiProviderType,
        baseUrl: String?,
        modelName: String?,
    ) {
        val resolvedBaseUrl = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: providerType.defaultBaseUrl
        val resolvedModelName = modelName?.trim()?.takeIf { it.isNotEmpty() } ?: providerType.defaultModelName
        dataStore.edit { prefs ->
            prefs[KEY_PROVIDER_TYPE] = providerType.name
            prefs[KEY_BASE_URL] = resolvedBaseUrl
            prefs[KEY_MODEL_NAME] = resolvedModelName
        }
    }

    override suspend fun updateBaseUrl(baseUrl: String) {
        val trimmed = baseUrl.trim()
        dataStore.edit { prefs ->
            val provider = parseProviderType(prefs[KEY_PROVIDER_TYPE])
            prefs[KEY_BASE_URL] = trimmed.ifEmpty { provider.defaultBaseUrl }
        }
    }

    override suspend fun updateModelName(modelName: String) {
        val trimmed = modelName.trim()
        dataStore.edit { prefs ->
            val provider = parseProviderType(prefs[KEY_PROVIDER_TYPE])
            prefs[KEY_MODEL_NAME] = trimmed.ifEmpty { provider.defaultModelName }
        }
    }

    override suspend fun updateMaxSteps(maxSteps: Int) {
        val clamped = maxSteps.coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)
        dataStore.edit { prefs ->
            prefs[KEY_MAX_STEPS] = clamped
        }
    }

    override suspend fun updateBridgeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_BRIDGE_ENABLED] = enabled
        }
    }

    override suspend fun updateBridgePort(port: Int) {
        val clamped = port.coerceIn(AiAgentDefaults.MIN_BRIDGE_PORT, AiAgentDefaults.MAX_BRIDGE_PORT)
        dataStore.edit { prefs ->
            prefs[KEY_BRIDGE_PORT] = clamped
        }
    }

    override suspend fun saveRoutine(routine: OfflineUiRoutine) {
        if (routine.id.isBlank()) return
        dataStore.edit { prefs ->
            val existing = prefs[KEY_ROUTINES_JSON]?.let(routineCodec::decodeRoutines).orEmpty()
            val existingIndex = existing.indexOfFirst { it.id == routine.id }
            val updated = if (existingIndex >= 0) {
                existing.toMutableList().apply { set(existingIndex, routine) }
            } else {
                existing + routine
            }
            prefs[KEY_ROUTINES_JSON] = routineCodec.encodeRoutines(updated)
        }
    }

    override suspend fun deleteRoutine(routineId: String) {
        dataStore.edit { prefs ->
            val existing = prefs[KEY_ROUTINES_JSON]?.let(routineCodec::decodeRoutines).orEmpty()
            val updated = existing.filterNot { it.id == routineId }
            prefs[KEY_ROUTINES_JSON] = routineCodec.encodeRoutines(updated)
        }
    }

    override suspend fun replaceRoutines(routines: List<OfflineUiRoutine>) {
        dataStore.edit { prefs ->
            prefs[KEY_ROUTINES_JSON] = routineCodec.encodeRoutines(routines)
        }
    }

    private fun Preferences.toAiAgentConfig(): AiAgentConfig {
        val provider = parseProviderType(this[KEY_PROVIDER_TYPE])
        val baseUrl = this[KEY_BASE_URL]?.trim()?.takeIf { it.isNotEmpty() } ?: provider.defaultBaseUrl
        val modelName = this[KEY_MODEL_NAME]?.trim()?.takeIf { it.isNotEmpty() } ?: provider.defaultModelName
        val maxSteps = (this[KEY_MAX_STEPS] ?: AiAgentDefaults.DEFAULT_MAX_STEPS)
            .coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)
        val bridgeEnabled = this[KEY_BRIDGE_ENABLED] ?: false
        val bridgePort = (this[KEY_BRIDGE_PORT] ?: AiAgentDefaults.DEFAULT_BRIDGE_PORT)
            .coerceIn(AiAgentDefaults.MIN_BRIDGE_PORT, AiAgentDefaults.MAX_BRIDGE_PORT)
        val routines = this[KEY_ROUTINES_JSON]?.let(routineCodec::decodeRoutines).orEmpty()

        return AiAgentConfig(
            providerType = provider,
            baseUrl = baseUrl,
            modelName = modelName,
            maxSteps = maxSteps,
            bridgeEnabled = bridgeEnabled,
            bridgePort = bridgePort,
            routines = routines,
        )
    }

    private fun parseProviderType(raw: String?): AiProviderType =
        raw?.let { name -> AiProviderType.entries.firstOrNull { it.name == name } } ?: AiProviderType.GEMINI

    internal companion object {
        const val PREFERENCES_FILE_NAME = "ai_agent_settings"

        val KEY_PROVIDER_TYPE: Preferences.Key<String> = stringPreferencesKey("provider_type")
        val KEY_BASE_URL: Preferences.Key<String> = stringPreferencesKey("base_url")
        val KEY_MODEL_NAME: Preferences.Key<String> = stringPreferencesKey("model_name")
        val KEY_MAX_STEPS: Preferences.Key<Int> = intPreferencesKey("max_steps")
        val KEY_BRIDGE_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("bridge_enabled")
        val KEY_BRIDGE_PORT: Preferences.Key<Int> = intPreferencesKey("bridge_port")
        val KEY_ROUTINES_JSON: Preferences.Key<String> = stringPreferencesKey("routines_json")
    }
}

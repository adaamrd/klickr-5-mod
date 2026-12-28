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
package com.buzbuz.smartautoclicker.core.processing.data.processor.reliability

import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository

/**
 * Coordinates loading, dirty-tracking, flushing, and clearing persistent counter checkpoints in
 * DataStore for a single scenario without writing when no counters are marked persistent.
 */
internal class CounterCheckpointCoordinator(
    private val scenarioId: Long,
    private val settingsRepository: SettingsRepository,
) {

    private val lock = Any()
    private var persistentNames: Set<String> = emptySet()
    private val checkpoints: MutableMap<String, Double> = mutableMapOf()
    private var dirty: Boolean = false

    suspend fun loadInitialValues(): Map<String, Double> {
        val names = settingsRepository.getPersistentCounterNames(scenarioId)
        if (names.isEmpty()) {
            synchronized(lock) {
                persistentNames = emptySet()
                checkpoints.clear()
                dirty = false
            }
            return emptyMap()
        }

        val saved = settingsRepository.getCounterCheckpoints(scenarioId)
        val filtered = saved.filterKeys { it in names }

        synchronized(lock) {
            persistentNames = names.toSet()
            checkpoints.clear()
            checkpoints.putAll(filtered)
            dirty = false
        }

        return filtered
    }

    fun onCounterChanged(name: String, value: Double) {
        synchronized(lock) {
            if (name !in persistentNames) return
            if (checkpoints.containsKey(name) && checkpoints[name] == value) return
            checkpoints[name] = value
            dirty = true
        }
    }

    suspend fun flushIfDirty() {
        val snapshot = synchronized(lock) {
            if (!dirty || persistentNames.isEmpty()) return
            dirty = false
            checkpoints.toMap()
        }

        try {
            settingsRepository.saveCounterCheckpoints(scenarioId, snapshot)
        } catch (t: Throwable) {
            synchronized(lock) {
                if (persistentNames.isNotEmpty()) dirty = true
            }
            throw t
        }
    }

    suspend fun forceSave() {
        val snapshot = synchronized(lock) {
            if (persistentNames.isEmpty() || checkpoints.isEmpty()) return
            dirty = false
            checkpoints.toMap()
        }

        try {
            settingsRepository.saveCounterCheckpoints(scenarioId, snapshot)
        } catch (t: Throwable) {
            synchronized(lock) {
                if (persistentNames.isNotEmpty()) dirty = true
            }
            throw t
        }
    }

    suspend fun resetCheckpoints() {
        synchronized(lock) {
            checkpoints.clear()
            dirty = false
        }
        settingsRepository.clearCounterCheckpoints(scenarioId)
    }
}

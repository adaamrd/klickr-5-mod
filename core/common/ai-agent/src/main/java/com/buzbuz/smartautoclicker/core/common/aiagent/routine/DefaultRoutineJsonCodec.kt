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
package com.buzbuz.smartautoclicker.core.common.aiagent.routine

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 100% reflection-free JSON codec for [OfflineUiRoutine] using `kotlinx.serialization.json`
 * builders and DOM parsing (no `@Serializable` compiler plugin, safe under R8).
 */
@Singleton
class DefaultRoutineJsonCodec @Inject constructor() : RoutineJsonCodec {

    override fun encodeRoutine(routine: OfflineUiRoutine): String =
        encodeRoutineObject(routine).toString()

    override fun encodeRoutines(routines: List<OfflineUiRoutine>): String =
        buildJsonArray {
            for (routine in routines) {
                add(encodeRoutineObject(routine))
            }
        }.toString()

    override fun decodeRoutine(json: String): Result<OfflineUiRoutine> = try {
        val element = Json.parseToJsonElement(json)
        val obj = element as? JsonObject
            ?: return Result.failure(IllegalArgumentException("Routine JSON must be an object"))
        decodeRoutineObject(obj)
    } catch (ex: Exception) {
        Result.failure(IllegalArgumentException("Invalid routine JSON: ${ex.message}", ex))
    }

    override fun decodeRoutines(json: String): List<OfflineUiRoutine> {
        if (json.isBlank()) return emptyList()
        return try {
            val array = Json.parseToJsonElement(json) as? JsonArray ?: return emptyList()
            array.mapNotNull { item ->
                (item as? JsonObject)?.let { decodeRoutineObject(it).getOrNull() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeRoutineObject(routine: OfflineUiRoutine): JsonObject = buildJsonObject {
        put(KEY_ID, routine.id)
        put(KEY_NAME, routine.name)
        put(
            KEY_STEPS,
            buildJsonArray {
                for (step in routine.steps) {
                    add(encodeStepObject(step))
                }
            },
        )
    }

    private fun encodeStepObject(step: OfflineRoutineStep): JsonObject = buildJsonObject {
        when (step) {
            is OfflineRoutineStep.TapText -> {
                put(KEY_TYPE, TYPE_TAP_TEXT)
                put(KEY_TEXT, step.text)
                put(KEY_EXACT, step.exact)
            }
            is OfflineRoutineStep.TapId -> {
                put(KEY_TYPE, TYPE_TAP_ID)
                put(KEY_VIEW_ID, step.viewId)
            }
            is OfflineRoutineStep.TapCoords -> {
                put(KEY_TYPE, TYPE_TAP_COORDS)
                put(KEY_X, step.x.coerceAtLeast(0))
                put(KEY_Y, step.y.coerceAtLeast(0))
                put(KEY_DURATION_MS, step.durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS))
            }
            is OfflineRoutineStep.Swipe -> {
                put(KEY_TYPE, TYPE_SWIPE)
                put(KEY_START_X, step.startX.coerceAtLeast(0))
                put(KEY_START_Y, step.startY.coerceAtLeast(0))
                put(KEY_END_X, step.endX.coerceAtLeast(0))
                put(KEY_END_Y, step.endY.coerceAtLeast(0))
                put(KEY_DURATION_MS, step.durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS))
            }
            is OfflineRoutineStep.TypeText -> {
                put(KEY_TYPE, TYPE_TYPE_TEXT)
                put(KEY_TEXT, step.text)
                put(KEY_SUBMIT, step.submit)
            }
            is OfflineRoutineStep.Back -> put(KEY_TYPE, TYPE_BACK)
            is OfflineRoutineStep.Home -> put(KEY_TYPE, TYPE_HOME)
            is OfflineRoutineStep.Recents -> put(KEY_TYPE, TYPE_RECENTS)
            is OfflineRoutineStep.WaitForText -> {
                put(KEY_TYPE, TYPE_WAIT_FOR_TEXT)
                put(KEY_TEXT, step.text)
                put(KEY_TIMEOUT_MS, step.timeoutMs.coerceIn(MIN_WAIT_FOR_TEXT_MS, MAX_WAIT_MS))
            }
            is OfflineRoutineStep.WaitMs -> {
                put(KEY_TYPE, TYPE_WAIT_MS)
                put(KEY_DURATION_MS, step.durationMs.coerceIn(MIN_WAIT_MS, MAX_WAIT_MS))
            }
            is OfflineRoutineStep.LaunchApp -> {
                put(KEY_TYPE, TYPE_LAUNCH_APP)
                put(KEY_PACKAGE_NAME, step.packageName)
            }
            is OfflineRoutineStep.AssertText -> {
                put(KEY_TYPE, TYPE_ASSERT_TEXT)
                put(KEY_TEXT, step.text)
            }
        }
    }

    private fun decodeRoutineObject(obj: JsonObject): Result<OfflineUiRoutine> {
        val id = obj.requireNonBlankString(KEY_ID)
            ?: return Result.failure(IllegalArgumentException("Routine 'id' must be a non-blank string"))
        val name = obj.requireNonBlankString(KEY_NAME)
            ?: return Result.failure(IllegalArgumentException("Routine 'name' must be a non-blank string"))
        val stepsArray = obj[KEY_STEPS] as? JsonArray
            ?: return Result.failure(IllegalArgumentException("Routine 'steps' must be an array"))
        if (stepsArray.isEmpty()) {
            return Result.failure(IllegalArgumentException("Routine 'steps' must not be empty"))
        }

        val steps = ArrayList<OfflineRoutineStep>(stepsArray.size)
        for ((index, element) in stepsArray.withIndex()) {
            val stepObj = element as? JsonObject
                ?: return Result.failure(IllegalArgumentException("Step $index must be a JSON object"))
            val decoded = decodeStepObject(stepObj, index)
                .getOrElse { error -> return Result.failure(error) }
            steps.add(decoded)
        }

        return Result.success(
            OfflineUiRoutine(
                id = id,
                name = name,
                steps = steps,
            ),
        )
    }

    private fun decodeStepObject(obj: JsonObject, index: Int): Result<OfflineRoutineStep> {
        val rawType = obj.requireNonBlankString(KEY_TYPE)
            ?: return failStep(index, "missing or blank 'type'")
        val normalizedType = rawType.lowercase().replace("_", "").replace("-", "")

        return when (normalizedType) {
            "taptext" -> {
                val text = obj.requireNonBlankString(KEY_TEXT)
                    ?: return failStep(index, "tapText requires non-blank 'text'")
                val exact = obj.optionalBoolean(KEY_EXACT, defaultValue = false)
                    ?: return failStep(index, "tapText 'exact' must be a boolean")
                Result.success(OfflineRoutineStep.TapText(text = text, exact = exact))
            }
            "tapid" -> {
                val viewId = obj.requireNonBlankString(KEY_VIEW_ID)
                    ?: return failStep(index, "tapId requires non-blank 'viewId'")
                Result.success(OfflineRoutineStep.TapId(viewId = viewId))
            }
            "tapcoords" -> {
                val x = obj.requireNonNegativeInt(KEY_X)
                    ?: return failStep(index, "tapCoords requires non-negative integer 'x'")
                val y = obj.requireNonNegativeInt(KEY_Y)
                    ?: return failStep(index, "tapCoords requires non-negative integer 'y'")
                val durationMs = obj.optionalLong(KEY_DURATION_MS, DEFAULT_TAP_DURATION_MS)
                    ?: return failStep(index, "tapCoords 'durationMs' must be an integer")
                Result.success(
                    OfflineRoutineStep.TapCoords(
                        x = x,
                        y = y,
                        durationMs = durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS),
                    ),
                )
            }
            "swipe" -> {
                val startX = obj.requireNonNegativeInt(KEY_START_X)
                    ?: return failStep(index, "swipe requires non-negative integer 'startX'")
                val startY = obj.requireNonNegativeInt(KEY_START_Y)
                    ?: return failStep(index, "swipe requires non-negative integer 'startY'")
                val endX = obj.requireNonNegativeInt(KEY_END_X)
                    ?: return failStep(index, "swipe requires non-negative integer 'endX'")
                val endY = obj.requireNonNegativeInt(KEY_END_Y)
                    ?: return failStep(index, "swipe requires non-negative integer 'endY'")
                val durationMs = obj.optionalLong(KEY_DURATION_MS, DEFAULT_SWIPE_DURATION_MS)
                    ?: return failStep(index, "swipe 'durationMs' must be an integer")
                Result.success(
                    OfflineRoutineStep.Swipe(
                        startX = startX,
                        startY = startY,
                        endX = endX,
                        endY = endY,
                        durationMs = durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS),
                    ),
                )
            }
            "typetext" -> {
                val text = obj.requireNonEmptyString(KEY_TEXT)
                    ?: return failStep(index, "typeText requires non-empty string 'text'")
                val submit = obj.optionalBoolean(KEY_SUBMIT, defaultValue = false)
                    ?: return failStep(index, "typeText 'submit' must be a boolean")
                Result.success(OfflineRoutineStep.TypeText(text = text, submit = submit))
            }
            "back" -> Result.success(OfflineRoutineStep.Back)
            "home" -> Result.success(OfflineRoutineStep.Home)
            "recents" -> Result.success(OfflineRoutineStep.Recents)
            "waitfortext" -> {
                val text = obj.requireNonBlankString(KEY_TEXT)
                    ?: return failStep(index, "waitForText requires non-blank 'text'")
                val timeoutMs = obj.optionalLong(KEY_TIMEOUT_MS, DEFAULT_WAIT_FOR_TEXT_MS)
                    ?: return failStep(index, "waitForText 'timeoutMs' must be an integer")
                Result.success(
                    OfflineRoutineStep.WaitForText(
                        text = text,
                        timeoutMs = timeoutMs.coerceIn(MIN_WAIT_FOR_TEXT_MS, MAX_WAIT_MS),
                    ),
                )
            }
            "waitms" -> {
                val durationMs = obj.requireLong(KEY_DURATION_MS)
                    ?: return failStep(index, "waitMs requires integer 'durationMs'")
                Result.success(
                    OfflineRoutineStep.WaitMs(
                        durationMs = durationMs.coerceIn(MIN_WAIT_MS, MAX_WAIT_MS),
                    ),
                )
            }
            "launchapp" -> {
                val packageName = obj.requireNonBlankString(KEY_PACKAGE_NAME)
                    ?: return failStep(index, "launchApp requires non-blank 'packageName'")
                Result.success(OfflineRoutineStep.LaunchApp(packageName = packageName))
            }
            "asserttext" -> {
                val text = obj.requireNonBlankString(KEY_TEXT)
                    ?: return failStep(index, "assertText requires non-blank 'text'")
                Result.success(OfflineRoutineStep.AssertText(text = text))
            }
            else -> failStep(index, "unknown step type '$rawType'")
        }
    }

    private fun failStep(index: Int, reason: String): Result<OfflineRoutineStep> =
        Result.failure(IllegalArgumentException("Invalid step $index: $reason"))

    private fun JsonObject.requireNonBlankString(key: String): String? {
        val prim = this[key] as? JsonPrimitive ?: return null
        if (!prim.isString) return null
        return prim.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.requireNonEmptyString(key: String): String? {
        val prim = this[key] as? JsonPrimitive ?: return null
        if (!prim.isString) return null
        return prim.content.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.optionalBoolean(key: String, defaultValue: Boolean): Boolean? {
        val element: JsonElement = this[key] ?: return defaultValue
        val prim = element as? JsonPrimitive ?: return null
        if (prim.isString) return null
        return prim.booleanOrNull
    }

    private fun JsonObject.requireLong(key: String): Long? {
        val prim = this[key] as? JsonPrimitive ?: return null
        if (prim.isString) return null
        return prim.content.toLongOrNull()
    }

    private fun JsonObject.optionalLong(key: String, defaultValue: Long): Long? {
        if (!containsKey(key)) return defaultValue
        return requireLong(key)
    }

    private fun JsonObject.requireNonNegativeInt(key: String): Int? {
        val value = requireLong(key) ?: return null
        if (value < 0L || value > Int.MAX_VALUE.toLong()) return null
        return value.toInt()
    }

    internal companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_STEPS = "steps"
        const val KEY_TYPE = "type"
        const val KEY_TEXT = "text"
        const val KEY_EXACT = "exact"
        const val KEY_VIEW_ID = "viewId"
        const val KEY_X = "x"
        const val KEY_Y = "y"
        const val KEY_START_X = "startX"
        const val KEY_START_Y = "startY"
        const val KEY_END_X = "endX"
        const val KEY_END_Y = "endY"
        const val KEY_DURATION_MS = "durationMs"
        const val KEY_SUBMIT = "submit"
        const val KEY_TIMEOUT_MS = "timeoutMs"
        const val KEY_PACKAGE_NAME = "packageName"

        const val TYPE_TAP_TEXT = "tapText"
        const val TYPE_TAP_ID = "tapId"
        const val TYPE_TAP_COORDS = "tapCoords"
        const val TYPE_SWIPE = "swipe"
        const val TYPE_TYPE_TEXT = "typeText"
        const val TYPE_BACK = "back"
        const val TYPE_HOME = "home"
        const val TYPE_RECENTS = "recents"
        const val TYPE_WAIT_FOR_TEXT = "waitForText"
        const val TYPE_WAIT_MS = "waitMs"
        const val TYPE_LAUNCH_APP = "launchApp"
        const val TYPE_ASSERT_TEXT = "assertText"

        const val MIN_GESTURE_MS = 1L
        const val MAX_GESTURE_MS = 5_000L
        const val MIN_WAIT_MS = 0L
        const val MIN_WAIT_FOR_TEXT_MS = 100L
        const val MAX_WAIT_MS = 60_000L

        const val DEFAULT_TAP_DURATION_MS = 80L
        const val DEFAULT_SWIPE_DURATION_MS = 300L
        const val DEFAULT_WAIT_FOR_TEXT_MS = 5_000L
    }
}

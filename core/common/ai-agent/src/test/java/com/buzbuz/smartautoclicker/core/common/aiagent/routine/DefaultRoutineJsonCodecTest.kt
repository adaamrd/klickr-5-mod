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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultRoutineJsonCodecTest {

    private val codec = DefaultRoutineJsonCodec()

    @Test
    fun roundTrip_all12StepTypes() {
        val original = OfflineUiRoutine(
            id = "daily-check",
            name = "Daily Check",
            steps = listOf(
                OfflineRoutineStep.LaunchApp("com.example.app"),
                OfflineRoutineStep.WaitForText("Welcome", timeoutMs = 4_000L),
                OfflineRoutineStep.TapText("Play", exact = true),
                OfflineRoutineStep.TapId("com.example.app:id/btn_ok"),
                OfflineRoutineStep.TapCoords(x = 540, y = 1200, durationMs = 120L),
                OfflineRoutineStep.Swipe(startX = 100, startY = 800, endX = 900, endY = 800, durationMs = 450L),
                OfflineRoutineStep.TypeText("hello world", submit = true),
                OfflineRoutineStep.WaitMs(durationMs = 750L),
                OfflineRoutineStep.AssertText("Done"),
                OfflineRoutineStep.Back,
                OfflineRoutineStep.Home,
                OfflineRoutineStep.Recents,
            ),
        )

        val encoded = codec.encodeRoutine(original)
        val decoded = codec.decodeRoutine(encoded)

        assertTrue(decoded.isSuccess)
        assertEquals(original, decoded.getOrThrow())
    }

    @Test
    fun decodeRoutine_acceptsCaseInsensitiveAndSnakeCaseAliases() {
        val json = """
            {
              "id": "alias-test",
              "name": "Alias Test",
              "steps": [
                { "type": "tap_text", "text": "Start" },
                { "type": "TAP_ID", "viewId": "confirm" },
                { "type": "tap-coords", "x": 10, "y": 20 },
                { "type": "type_text", "text": "abc" },
                { "type": "wait_for_text", "text": "Ready" },
                { "type": "wait_ms", "durationMs": 200 },
                { "type": "launch_app", "packageName": "com.pkg" },
                { "type": "assert_text", "text": "OK" }
              ]
            }
        """.trimIndent()

        val decoded = codec.decodeRoutine(json).getOrThrow()

        assertEquals(8, decoded.steps.size)
        assertEquals(OfflineRoutineStep.TapText("Start", exact = false), decoded.steps[0])
        assertEquals(OfflineRoutineStep.TapId("confirm"), decoded.steps[1])
        assertEquals(OfflineRoutineStep.TapCoords(10, 20, durationMs = 80L), decoded.steps[2])
        assertEquals(OfflineRoutineStep.TypeText("abc", submit = false), decoded.steps[3])
        assertEquals(OfflineRoutineStep.WaitForText("Ready", timeoutMs = 5_000L), decoded.steps[4])
        assertEquals(OfflineRoutineStep.WaitMs(200L), decoded.steps[5])
        assertEquals(OfflineRoutineStep.LaunchApp("com.pkg"), decoded.steps[6])
        assertEquals(OfflineRoutineStep.AssertText("OK"), decoded.steps[7])
    }

    @Test
    fun decodeRoutine_rejectsInvalidJsonBlankFieldsEmptyStepsAndUnknownType() {
        assertTrue(codec.decodeRoutine("not json").isFailure)
        assertTrue(codec.decodeRoutine("[]").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"","name":"A","steps":[{"type":"back"}]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":" ","steps":[{"type":"back"}]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":"A","steps":[]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":"A","steps":[{"type":"shellExec"}]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":"A","steps":[{"type":"tapCoords","x":-1,"y":2}]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":"A","steps":[{"type":"tapCoords","x":"10","y":2}]}""").isFailure)
        assertTrue(codec.decodeRoutine("""{"id":"1","name":"A","steps":[{"type":"typeText","text":""}]}""").isFailure)
    }

    @Test
    fun durations_areClampedOnDecodeAndEncode() {
        val json = """
            {
              "id": "clamp",
              "name": "Clamp",
              "steps": [
                { "type": "tapCoords", "x": 1, "y": 2, "durationMs": 0 },
                { "type": "swipe", "startX": 1, "startY": 2, "endX": 3, "endY": 4, "durationMs": 99999 },
                { "type": "waitForText", "text": "Hi", "timeoutMs": 5 },
                { "type": "waitMs", "durationMs": -50 },
                { "type": "waitMs", "durationMs": 999999 }
              ]
            }
        """.trimIndent()

        val decoded = codec.decodeRoutine(json).getOrThrow()

        assertEquals(1L, (decoded.steps[0] as OfflineRoutineStep.TapCoords).durationMs)
        assertEquals(5_000L, (decoded.steps[1] as OfflineRoutineStep.Swipe).durationMs)
        assertEquals(100L, (decoded.steps[2] as OfflineRoutineStep.WaitForText).timeoutMs)
        assertEquals(0L, (decoded.steps[3] as OfflineRoutineStep.WaitMs).durationMs)
        assertEquals(60_000L, (decoded.steps[4] as OfflineRoutineStep.WaitMs).durationMs)
    }

    @Test
    fun decodeRoutines_handlesBlankInputAndSkipsCorruptedEntries() {
        assertTrue(codec.decodeRoutines("   ").isEmpty())
        val raw = """
            [
              {"id":"ok","name":"Valid","steps":[{"type":"home"}]},
              {"id":"bad","name":"Invalid","steps":[]}
            ]
        """.trimIndent()

        val list = codec.decodeRoutines(raw)
        assertEquals(1, list.size)
        assertEquals("ok", list[0].id)
    }
}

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
package com.buzbuz.smartautoclicker.feature.backup.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiScenarioPromptBuilderTest {

    @Test
    fun `buildPrompt includes normalized portrait and landscape resolution and schema versions`() {
        // Passing landscape dimensions still yields normalized portrait first, then landscape.
        val prompt = AiScenarioPromptBuilder.buildPrompt(screenWidthPx = 2712, screenHeightPx = 1220)

        assertTrue(prompt.contains("portrait 1220x2712 px"))
        assertTrue(prompt.contains("landscape 2712x1220 px"))
        assertTrue(prompt.contains("version = ${AiScenarioPromptBuilder.DUMB_SCHEMA_VERSION}"))
        assertTrue(prompt.contains("version = ${AiScenarioPromptBuilder.SMART_SCHEMA_VERSION}"))
        assertTrue(prompt.contains("NO markdown".lowercase()) || prompt.contains("no markdown fences"))
        assertTrue(prompt.contains("ON_IMAGE_DETECTED"))
    }

    @Test
    fun `buildPrompt embeds valid dumb and smart JSON examples matching backup structure`() {
        val prompt = AiScenarioPromptBuilder.buildPrompt(screenWidthPx = 1080, screenHeightPx = 2400)
        val jsonBlocks = extractTopLevelJsonObjects(prompt)

        assertEquals(2, jsonBlocks.size)

        val dumbRoot = Json.parseToJsonElement(jsonBlocks[0]).jsonObject
        assertEquals(3, dumbRoot.getValue("version").jsonPrimitive.int)
        assertEquals(1080, dumbRoot.getValue("screenWidth").jsonPrimitive.int)
        assertEquals(2400, dumbRoot.getValue("screenHeight").jsonPrimitive.int)
        val dumbScenario = dumbRoot.getValue("dumbScenario").jsonObject
        assertTrue(dumbScenario.containsKey("scenario"))
        assertTrue(dumbScenario.containsKey("stats"))
        assertTrue(dumbScenario.getValue("dumbActions").jsonArray.isNotEmpty())

        val smartRoot = Json.parseToJsonElement(jsonBlocks[1]).jsonObject
        assertEquals(29, smartRoot.getValue("version").jsonPrimitive.int)
        assertEquals(1080, smartRoot.getValue("screenWidth").jsonPrimitive.int)
        assertEquals(2400, smartRoot.getValue("screenHeight").jsonPrimitive.int)
        val smartScenario = smartRoot.getValue("scenario").jsonObject
        assertTrue(smartScenario.containsKey("scenario"))
        assertTrue(smartScenario.containsKey("counters"))
        val groups = smartScenario.getValue("eventGroups").jsonArray
        assertTrue(groups.isNotEmpty())
        val firstGroup = groups[0].jsonObject
        assertTrue(firstGroup.containsKey("group"))
        val firstEvent = firstGroup.getValue("events").jsonArray[0].jsonObject
        assertTrue(firstEvent.containsKey("event"))
        assertTrue(firstEvent.getValue("conditions").jsonArray.isNotEmpty())
        val firstAction = firstEvent.getValue("actions").jsonArray[0].jsonObject
        assertTrue(firstAction.containsKey("gestureFingers"))
        assertTrue(firstAction.containsKey("intentExtras"))
        assertTrue(firstAction.containsKey("eventsToggle"))
    }

    @Test
    fun `buildPrompt handles non-positive dimensions gracefully`() {
        val prompt = AiScenarioPromptBuilder.buildPrompt(screenWidthPx = 0, screenHeightPx = -10)

        assertTrue(prompt.contains("unavailable"))
        assertEquals(2, extractTopLevelJsonObjects(prompt).size)
    }

    private fun extractTopLevelJsonObjects(text: String): List<String> {
        val blocks = mutableListOf<String>()
        var startIndex = -1
        var depth = 0
        var inString = false
        var escaped = false

        for (i in text.indices) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> if (depth > 0) inString = true
                '{' -> {
                    if (depth == 0) startIndex = i
                    depth++
                }
                '}' -> {
                    depth--
                    if (depth == 0 && startIndex >= 0) {
                        blocks.add(text.substring(startIndex, i + 1))
                        startIndex = -1
                    }
                }
            }
        }
        return blocks
    }
}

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

import com.buzbuz.smartautoclicker.core.dumb.data.database.DUMB_DATABASE_VERSION

/**
 * Builds a compact, schema-accurate prompt for generating Klick'r raw scenario `.json` files with an AI assistant.
 */
object AiScenarioPromptBuilder {

    const val SMART_SCHEMA_VERSION = 29
    const val DUMB_SCHEMA_VERSION = DUMB_DATABASE_VERSION

    fun buildPrompt(screenWidthPx: Int, screenHeightPx: Int): String {
        val hasValidSize = screenWidthPx > 0 && screenHeightPx > 0
        val portraitWidth = if (hasValidSize) minOf(screenWidthPx, screenHeightPx) else 1080
        val portraitHeight = if (hasValidSize) maxOf(screenWidthPx, screenHeightPx) else 2400
        val landscapeWidth = portraitHeight
        val landscapeHeight = portraitWidth
        val centerX = portraitWidth / 2
        val centerY = portraitHeight / 2

        val resolutionLine = if (hasValidSize) {
            "- Target device screen size: portrait ${portraitWidth}x${portraitHeight} px, landscape ${landscapeWidth}x${landscapeHeight} px."
        } else {
            "- Target device screen size: unavailable (example below uses ${portraitWidth}x${portraitHeight} px; replace with your real screen size)."
        }

        return buildString {
            appendLine("Generate a valid Klick'r scenario JSON file matching one of the two schemas below.")
            appendLine(resolutionLine)
            appendLine("- Set screenWidth and screenHeight to match the target app orientation.")
            appendLine("- Output ONLY a single raw JSON object (no markdown fences, no comments, no trailing commas, no extra unknown keys).")
            appendLine("- Save the output as a .json file and import it using Backup -> Import Raw Scenario .json.")
            appendLine()
            appendLine("## Option 1: Simple (dumb) scenario (version = $DUMB_SCHEMA_VERSION)")
            appendLine("Requirements: root must include \"dumbScenario\"; \"dumbActions\" must be non-empty; \"stats\" must be null.")
            appendLine("Action types: \"CLICK\" (x, y, pressDuration), \"PAUSE\" (pauseDuration), \"GESTURE\" (populate gestureFingers with finger keys: id, dumbActionId, index, startTimeMs; and motions list with keys: id, fingerId, index, motionType \"PRESS\"|\"MOVE\"|\"WAIT\"|\"RELEASE\", durationMs, x, y).")
            appendLine("{")
            appendLine("  \"version\": $DUMB_SCHEMA_VERSION,")
            appendLine("  \"screenWidth\": $portraitWidth,")
            appendLine("  \"screenHeight\": $portraitHeight,")
            appendLine("  \"dumbScenario\": {")
            appendLine("    \"scenario\": {")
            appendLine("      \"id\": 1,")
            appendLine("      \"name\": \"Example Simple\",")
            appendLine("      \"repeatCount\": 1,")
            appendLine("      \"isRepeatInfinite\": false,")
            appendLine("      \"maxDurationMin\": 1,")
            appendLine("      \"isDurationInfinite\": true,")
            appendLine("      \"randomize\": false")
            appendLine("    },")
            appendLine("    \"dumbActions\": [")
            appendLine("      {")
            appendLine("        \"action\": {")
            appendLine("          \"id\": 1,")
            appendLine("          \"dumbScenarioId\": 1,")
            appendLine("          \"priority\": 0,")
            appendLine("          \"name\": \"Tap center\",")
            appendLine("          \"type\": \"CLICK\",")
            appendLine("          \"pressDuration\": 80,")
            appendLine("          \"x\": $centerX,")
            appendLine("          \"y\": $centerY,")
            appendLine("          \"repeatCount\": 1,")
            appendLine("          \"isRepeatInfinite\": false,")
            appendLine("          \"repeatDelay\": 100")
            appendLine("        },")
            appendLine("        \"gestureFingers\": []")
            appendLine("      },")
            appendLine("      {")
            appendLine("        \"action\": {")
            appendLine("          \"id\": 2,")
            appendLine("          \"dumbScenarioId\": 1,")
            appendLine("          \"priority\": 1,")
            appendLine("          \"name\": \"Wait 1s\",")
            appendLine("          \"type\": \"PAUSE\",")
            appendLine("          \"pauseDuration\": 1000")
            appendLine("        },")
            appendLine("        \"gestureFingers\": []")
            appendLine("      }")
            appendLine("    ],")
            appendLine("    \"stats\": null")
            appendLine("  }")
            appendLine("}")
            appendLine()
            appendLine("## Option 2: Smart scenario (version = $SMART_SCHEMA_VERSION)")
            appendLine("Requirements: events live inside scenario.eventGroups[].events[]; include \"counters\": []; every event must have non-empty \"conditions\" and \"actions\"; do NOT use ON_IMAGE_DETECTED (raw JSON contains no PNG images).")
            appendLine("No-image condition types: ON_TIMER_REACHED (timerValueMs, restartWhenReached), ON_TEXT_DETECTED (textToDetect, areaLeft, areaTop, areaRight, areaBottom), ON_COLOR_DETECTED (colorRgba, threshold, areaLeft..areaBottom), ON_COUNTER_REACHED (counterName, counterComparisonOperation, counterOperationValueType, counterValue), ON_NUMBER_DETECTED, ON_BROADCAST_RECEIVED.")
            appendLine("Action types: PAUSE (pauseDuration), CLICK/GESTURE (use gestureFingers with xCoordinateType:\"LITERAL\", xLiteral, yCoordinateType:\"LITERAL\", yLiteral), CHANGE_COUNTER (counterName, counterOperation, counterOperationValueType, counterOperationValue), SYSTEM (systemActionType: \"BACK\"|\"HOME\"|\"RECENT_APPS\"), TEXT (textValue, textValidateInput).")
            appendLine("{")
            appendLine("  \"version\": $SMART_SCHEMA_VERSION,")
            appendLine("  \"screenWidth\": $portraitWidth,")
            appendLine("  \"screenHeight\": $portraitHeight,")
            appendLine("  \"scenario\": {")
            appendLine("    \"scenario\": {")
            appendLine("      \"id\": 1,")
            appendLine("      \"name\": \"Example Smart\",")
            appendLine("      \"detectionQuality\": 1200,")
            appendLine("      \"computeRate\": 0.0,")
            appendLine("      \"randomize\": false,")
            appendLine("      \"keepScreenOn\": false")
            appendLine("    },")
            appendLine("    \"eventGroups\": [")
            appendLine("      {")
            appendLine("        \"group\": {")
            appendLine("          \"id\": 1,")
            appendLine("          \"scenarioId\": 1,")
            appendLine("          \"name\": \"Main\",")
            appendLine("          \"enabledOnStart\": true,")
            appendLine("          \"priority\": 0")
            appendLine("        },")
            appendLine("        \"events\": [")
            appendLine("          {")
            appendLine("            \"event\": {")
            appendLine("              \"id\": 1,")
            appendLine("              \"groupId\": 1,")
            appendLine("              \"name\": \"Timer step\",")
            appendLine("              \"priority\": 0,")
            appendLine("              \"enabledOnStart\": true,")
            appendLine("              \"executionFlow\": \"BREAK_FRAME\",")
            appendLine("              \"detectionCooldownMs\": 500")
            appendLine("            },")
            appendLine("            \"conditions\": [")
            appendLine("              {")
            appendLine("                \"id\": 1,")
            appendLine("                \"eventId\": 1,")
            appendLine("                \"name\": \"Every 1s\",")
            appendLine("                \"type\": \"ON_TIMER_REACHED\",")
            appendLine("                \"priority\": 0,")
            appendLine("                \"shouldBeDetected\": true,")
            appendLine("                \"timerValueMs\": 1000,")
            appendLine("                \"restartWhenReached\": true")
            appendLine("              }")
            appendLine("            ],")
            appendLine("            \"actions\": [")
            appendLine("              {")
            appendLine("                \"action\": {")
            appendLine("                  \"id\": 1,")
            appendLine("                  \"eventId\": 1,")
            appendLine("                  \"priority\": 0,")
            appendLine("                  \"name\": \"Pause\",")
            appendLine("                  \"type\": \"PAUSE\",")
            appendLine("                  \"pauseDuration\": 250")
            appendLine("                },")
            appendLine("                \"gestureFingers\": [],")
            appendLine("                \"intentExtras\": [],")
            appendLine("                \"eventsToggle\": []")
            appendLine("              }")
            appendLine("            ]")
            appendLine("          }")
            appendLine("        ]")
            appendLine("      }")
            appendLine("    ],")
            appendLine("    \"counters\": []")
            appendLine("  }")
            appendLine("}")
        }.trimEnd()
    }
}

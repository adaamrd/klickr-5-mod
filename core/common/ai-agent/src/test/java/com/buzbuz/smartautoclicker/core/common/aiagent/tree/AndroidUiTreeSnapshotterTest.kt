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
package com.buzbuz.smartautoclicker.core.common.aiagent.tree

import android.accessibilityservice.AccessibilityService

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults

import io.mockk.every
import io.mockk.mockk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidUiTreeSnapshotterTest {

    @Test
    fun buildUiTreeSnapshot_prunesInvisibleZeroAreaOffscreenAndEmptyContainers() {
        val rawNodes = listOf(
            // Empty non-interactive container -> pruned
            rawNode(text = "", contentDesc = "", viewId = "", clickable = false),
            // Invisible button -> pruned
            rawNode(text = "Hidden", visibleToUser = false, clickable = true),
            // Zero width -> pruned
            rawNode(text = "ZeroW", left = 10, right = 10, top = 0, bottom = 50),
            // Negative height -> pruned
            rawNode(text = "NegH", left = 0, right = 50, top = 50, bottom = 20),
            // Completely offscreen right -> pruned
            rawNode(text = "Offscreen", left = 1200, right = 1300, top = 10, bottom = 60),
            // Completely offscreen above -> pruned
            rawNode(text = "Above", left = 10, right = 100, top = -100, bottom = 0),
            // Valid text node -> kept as [1]
            rawNode(text = "Play", clickable = true, left = 100, top = 200, right = 300, bottom = 280),
            // Valid interactive empty-text node -> kept as [2]
            rawNode(text = "", scrollable = true, left = 0, top = 300, right = 1080, bottom = 1900),
            // Valid contentDesc-only node -> kept as [3]
            rawNode(text = "", contentDesc = "Settings", left = 900, top = 50, right = 1020, bottom = 150),
        )

        val snapshot = buildUiTreeSnapshot(
            rawNodes = rawNodes,
            packageName = "com.example.app",
            screenWidth = 1080,
            screenHeight = 2400,
            capturedAtElapsedMs = 1234L,
            ownPackageName = "com.buzbuz.smartautoclicker",
        )

        assertEquals("com.example.app", snapshot.packageName)
        assertEquals(3, snapshot.nodes.size)
        assertEquals(listOf(1, 2, 3), snapshot.nodes.map { it.index })
        assertEquals("Play", snapshot.nodes[0].text)
        assertTrue(snapshot.nodes[1].scrollable)
        assertEquals("Settings", snapshot.nodes[2].contentDesc)
        assertEquals(1234L, snapshot.capturedAtElapsedMs)
    }

    @Test
    fun buildUiTreeSnapshot_skipsOwnPackageNameNodes() {
        val rawNodes = listOf(
            rawNode(packageName = "com.buzbuz.smartautoclicker", text = "Overlay", clickable = true),
            rawNode(packageName = "com.example.target", text = "Continue", clickable = true),
        )

        val snapshot = buildUiTreeSnapshot(
            rawNodes = rawNodes,
            packageName = "com.example.target",
            screenWidth = 1080,
            screenHeight = 2400,
            capturedAtElapsedMs = 100L,
            ownPackageName = "com.buzbuz.smartautoclicker",
        )

        assertEquals(1, snapshot.nodes.size)
        assertEquals("Continue", snapshot.nodes[0].text)
        assertEquals(1, snapshot.nodes[0].index)
    }

    @Test
    fun buildUiTreeSnapshot_clampsPartiallyOffscreenBounds() {
        val snapshot = buildUiTreeSnapshot(
            rawNodes = listOf(
                rawNode(text = "Edge", left = -20, top = 2350, right = 120, bottom = 2500),
            ),
            packageName = "com.example.app",
            screenWidth = 1080,
            screenHeight = 2400,
            capturedAtElapsedMs = 0L,
            ownPackageName = "com.buzbuz.smartautoclicker",
        )

        assertEquals(1, snapshot.nodes.size)
        val node = snapshot.nodes[0]
        assertEquals(0, node.left)
        assertEquals(2350, node.top)
        assertEquals(120, node.right)
        assertEquals(2400, node.bottom)
    }

    @Test
    fun buildUiTreeSnapshot_capsAt100Nodes() {
        val rawNodes = (1..150).map { i ->
            rawNode(
                text = "Item $i",
                clickable = true,
                left = 10,
                top = (i % 20) * 100,
                right = 500,
                bottom = (i % 20) * 100 + 80,
            )
        }

        val snapshot = buildUiTreeSnapshot(
            rawNodes = rawNodes,
            packageName = "com.example.list",
            screenWidth = 1080,
            screenHeight = 2400,
            capturedAtElapsedMs = 500L,
            ownPackageName = "com.buzbuz.smartautoclicker",
        )

        assertEquals(AiAgentDefaults.MAX_UI_TREE_NODES, snapshot.nodes.size)
        assertEquals(1, snapshot.nodes.first().index)
        assertEquals(100, snapshot.nodes.last().index)
        assertEquals("Item 1", snapshot.nodes.first().text)
        assertEquals("Item 100", snapshot.nodes.last().text)
    }

    @Test
    fun buildUiTreeSnapshot_structuralHashIsDeterministicAndChangesOnLayoutChange() {
        val baseNodes = listOf(rawNode(text = "OK", left = 100, top = 100, right = 300, bottom = 200))
        val movedNodes = listOf(rawNode(text = "OK", left = 120, top = 100, right = 320, bottom = 200))

        val first = buildUiTreeSnapshot(baseNodes, "com.app", 1080, 2400, 1L, "com.own")
        val second = buildUiTreeSnapshot(baseNodes, "com.app", 1080, 2400, 999L, "com.own")
        val moved = buildUiTreeSnapshot(movedNodes, "com.app", 1080, 2400, 2L, "com.own")

        assertEquals(16, first.structuralHash.length)
        assertEquals(first.structuralHash, second.structuralHash)
        assertNotEquals(first.structuralHash, moved.structuralHash)
    }

    @Test
    fun capture_nullService_returnsEmptySnapshotWithoutThrowing() {
        val snapshotter = AndroidUiTreeSnapshotter(clockMs = { 77L })

        val snapshot = snapshotter.capture(
            service = null,
            ownPackageName = "com.buzbuz.smartautoclicker",
            screenWidth = 1080,
            screenHeight = 2400,
        )

        assertTrue(snapshot.nodes.isEmpty())
        assertEquals(16, snapshot.structuralHash.length)
        assertEquals(77L, snapshot.capturedAtElapsedMs)
    }

    @Test
    fun capture_emptyOrThrowingGameTree_returnsEmptySnapshotSafely() {
        val nullRootService: AccessibilityService = mockk {
            every { rootInActiveWindow } returns null
        }
        val throwingService: AccessibilityService = mockk {
            every { rootInActiveWindow } throws IllegalStateException("Unity surface unavailable")
        }
        val snapshotter = AndroidUiTreeSnapshotter(clockMs = { 500L })

        val emptySnapshot = snapshotter.capture(nullRootService, "com.own", 2400, 1080)
        val throwingSnapshot = snapshotter.capture(throwingService, "com.own", 2400, 1080)

        assertTrue(emptySnapshot.nodes.isEmpty())
        assertEquals(16, emptySnapshot.structuralHash.length)
        assertTrue(throwingSnapshot.nodes.isEmpty())
        assertEquals(emptySnapshot.structuralHash, throwingSnapshot.structuralHash)
    }

    private fun rawNode(
        packageName: String = "com.example.app",
        text: String = "",
        contentDesc: String = "",
        viewId: String = "",
        className: String = "android.view.View",
        visibleToUser: Boolean = true,
        clickable: Boolean = false,
        editable: Boolean = false,
        scrollable: Boolean = false,
        left: Int = 10,
        top: Int = 10,
        right: Int = 200,
        bottom: Int = 100,
    ): RawUiNode = RawUiNode(
        packageName = packageName,
        text = text,
        contentDesc = contentDesc,
        viewId = viewId,
        className = className,
        visibleToUser = visibleToUser,
        clickable = clickable,
        editable = editable,
        scrollable = scrollable,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
    )
}

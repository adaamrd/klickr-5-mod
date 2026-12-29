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
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshotter

import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Pure-Kotlin representation of an accessibility node for deterministic pruning and unit tests. */
internal data class RawUiNode(
    val packageName: String,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val visibleToUser: Boolean,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * Filters raw accessibility nodes, excludes [ownPackageName], caps at [maxNodes],
 * assigns sequential 1-based indices matching Set-of-Mark badges, and computes a compact SHA-256 hash.
 */
internal fun buildUiTreeSnapshot(
    rawNodes: List<RawUiNode>,
    packageName: String,
    screenWidth: Int,
    screenHeight: Int,
    capturedAtElapsedMs: Long,
    ownPackageName: String,
    maxNodes: Int = AiAgentDefaults.MAX_UI_TREE_NODES,
): UiTreeSnapshot {
    val limit = maxNodes.coerceAtLeast(0)
    val kept = ArrayList<UiNodeElement>(minOf(rawNodes.size, limit))
    val hasScreenBounds = screenWidth > 0 && screenHeight > 0

    for (raw in rawNodes) {
        if (kept.size >= limit) break
        if (ownPackageName.isNotEmpty() && raw.packageName == ownPackageName) continue
        if (!raw.visibleToUser) continue
        if (raw.right <= raw.left || raw.bottom <= raw.top) continue

        val left: Int
        val top: Int
        val right: Int
        val bottom: Int
        if (hasScreenBounds) {
            if (raw.right <= 0 || raw.bottom <= 0 || raw.left >= screenWidth || raw.top >= screenHeight) {
                continue
            }
            left = raw.left.coerceIn(0, screenWidth)
            top = raw.top.coerceIn(0, screenHeight)
            right = raw.right.coerceIn(0, screenWidth)
            bottom = raw.bottom.coerceIn(0, screenHeight)
            if (right <= left || bottom <= top) continue
        } else {
            left = raw.left
            top = raw.top
            right = raw.right
            bottom = raw.bottom
        }

        val text = raw.text.trim()
        val contentDesc = raw.contentDesc.trim()
        val viewId = raw.viewId.trim()
        val isInteractive = raw.clickable || raw.editable || raw.scrollable
        val hasMeaningfulLabel = text.isNotEmpty() || contentDesc.isNotEmpty() || viewId.isNotEmpty()
        if (!isInteractive && !hasMeaningfulLabel) continue

        kept.add(
            UiNodeElement(
                index = kept.size + 1,
                text = text,
                contentDesc = contentDesc,
                viewId = viewId,
                className = raw.className.trim(),
                clickable = raw.clickable,
                editable = raw.editable,
                scrollable = raw.scrollable,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
            ),
        )
    }

    val resolvedPackage = packageName.trim()
    val structuralHash = computeStructuralHash(
        packageName = resolvedPackage,
        screenWidth = screenWidth,
        screenHeight = screenHeight,
        nodes = kept,
    )

    return UiTreeSnapshot(
        packageName = resolvedPackage,
        screenWidth = screenWidth,
        screenHeight = screenHeight,
        nodes = kept,
        structuralHash = structuralHash,
        capturedAtElapsedMs = capturedAtElapsedMs,
    )
}

internal fun computeStructuralHash(
    packageName: String,
    screenWidth: Int,
    screenHeight: Int,
    nodes: List<UiNodeElement>,
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val header = "$packageName|${screenWidth}x$screenHeight|${nodes.size}\n"
    digest.update(header.toByteArray(Charsets.UTF_8))

    for (node in nodes) {
        val flags = (if (node.clickable) 1 else 0) or
            (if (node.editable) 2 else 0) or
            (if (node.scrollable) 4 else 0)
        val line = "${node.index}|${node.viewId}|${node.className}|${node.text}|${node.contentDesc}|$flags|${node.left},${node.top},${node.right},${node.bottom}\n"
        digest.update(line.toByteArray(Charsets.UTF_8))
    }

    val hashBytes = digest.digest()
    val chars = CharArray(HASH_HEX_LENGTH)
    for (i in 0 until HASH_BYTE_PREFIX) {
        val v = hashBytes[i].toInt() and 0xFF
        chars[i * 2] = HEX_CHARS[v ushr 4]
        chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
    }
    return String(chars)
}

private const val HASH_BYTE_PREFIX = 8
private const val HASH_HEX_LENGTH = HASH_BYTE_PREFIX * 2
private val HEX_CHARS = "0123456789abcdef".toCharArray()

/**
 * Extracts a compact, pruned [UiTreeSnapshot] from `AccessibilityService.rootInActiveWindow`.
 * Safely handles empty or exception-throwing game trees (e.g. Unity/Unreal games like eFootball).
 */
@Singleton
class AndroidUiTreeSnapshotter internal constructor(
    private val clockMs: () -> Long,
) : UiTreeSnapshotter {

    @Inject
    constructor() : this(clockMs = { SystemClock.elapsedRealtime() })

    override fun capture(
        service: AccessibilityService?,
        ownPackageName: String,
        screenWidth: Int,
        screenHeight: Int,
    ): UiTreeSnapshot {
        val capturedAt = clockMs()
        if (service == null) {
            return buildUiTreeSnapshot(
                rawNodes = emptyList(),
                packageName = "",
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                capturedAtElapsedMs = capturedAt,
                ownPackageName = ownPackageName,
            )
        }

        val collected = ArrayList<RawUiNode>()
        var rootPackageName = ""
        try {
            val root = service.rootInActiveWindow
            if (root != null) {
                val pkg = root.packageName?.toString().orEmpty()
                if (ownPackageName.isEmpty() || pkg != ownPackageName) {
                    rootPackageName = pkg
                    val state = TraversalState()
                    traverseNode(
                        node = root,
                        ownPackageName = ownPackageName,
                        outNodes = collected,
                        depth = 0,
                        state = state,
                    )
                }
            }
        } catch (_: Throwable) {
            // Game surfaces or IPC races can fail while reading rootInActiveWindow; return empty valid snapshot.
        }

        return buildUiTreeSnapshot(
            rawNodes = collected,
            packageName = rootPackageName,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            capturedAtElapsedMs = capturedAt,
            ownPackageName = ownPackageName,
        )
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        ownPackageName: String,
        outNodes: MutableList<RawUiNode>,
        depth: Int,
        state: TraversalState,
    ) {
        if (depth > MAX_TREE_DEPTH || state.visited >= MAX_VISITED_NODES) return
        state.visited++

        val nodePackage = node.packageName?.toString().orEmpty()
        if (ownPackageName.isNotEmpty() && nodePackage == ownPackageName) return

        val rect = state.scratchRect
        node.getBoundsInScreen(rect)
        outNodes.add(
            RawUiNode(
                packageName = nodePackage,
                text = node.text?.toString().orEmpty(),
                contentDesc = node.contentDescription?.toString().orEmpty(),
                viewId = node.viewIdResourceName.orEmpty(),
                className = node.className?.toString().orEmpty(),
                visibleToUser = node.isVisibleToUser,
                clickable = node.isClickable,
                editable = node.isEditable,
                scrollable = node.isScrollable,
                left = rect.left,
                top = rect.top,
                right = rect.right,
                bottom = rect.bottom,
            ),
        )

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (state.visited >= MAX_VISITED_NODES) break
            val child = try {
                node.getChild(i)
            } catch (_: Throwable) {
                null
            } ?: continue

            try {
                traverseNode(
                    node = child,
                    ownPackageName = ownPackageName,
                    outNodes = outNodes,
                    depth = depth + 1,
                    state = state,
                )
            } finally {
                recycleIfLegacy(child)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleIfLegacy(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle()
            } catch (_: Exception) {
                // Ignore nodes already recycled by the framework.
            }
        }
    }

    private class TraversalState(
        var visited: Int = 0,
        val scratchRect: Rect = Rect(),
    )

    private companion object {
        const val MAX_TREE_DEPTH = 64
        const val MAX_VISITED_NODES = 2_000
    }
}

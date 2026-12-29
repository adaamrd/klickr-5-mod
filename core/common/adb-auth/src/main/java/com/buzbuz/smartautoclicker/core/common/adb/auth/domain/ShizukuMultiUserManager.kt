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
package com.buzbuz.smartautoclicker.core.common.adb.auth.domain

data class AndroidUserInfo(
    val id: Int,
    val name: String,
    val flagsHex: String,
    val isRunning: Boolean,
)

sealed interface MultiUserActionResult {
    data class Success(val message: String = "") : MultiUserActionResult
    data class UsersLoaded(val users: List<AndroidUserInfo>) : MultiUserActionResult
    data object ShizukuNotReady : MultiUserActionResult
    data class Failed(val message: String, val details: String = "") : MultiUserActionResult
}

/** Strictly allowlisted multi-user management backed by Shizuku shell service. */
interface ShizukuMultiUserManager {
    suspend fun listSecondaryUsers(): MultiUserActionResult
    suspend fun installAndGrantForUser(targetUserId: Int): MultiUserActionResult
    suspend fun copySyncFileToUser(fileName: String, targetUserId: Int): MultiUserActionResult
}

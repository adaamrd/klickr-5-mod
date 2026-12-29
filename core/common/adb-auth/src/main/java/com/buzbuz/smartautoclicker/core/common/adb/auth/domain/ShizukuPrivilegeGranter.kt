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

import kotlinx.coroutines.flow.StateFlow

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    READY,
}

enum class GrantCommandType {
    WRITE_SECURE_SETTINGS,
    ACCESS_RESTRICTED_SETTINGS,
    RUN_ANY_IN_BACKGROUND,
    PROJECT_MEDIA,
}

/** Grants Klick'r required shell permissions (`WRITE_SECURE_SETTINGS`, `appops`) through Shizuku. */
interface ShizukuPrivilegeGranter {

    val status: StateFlow<ShizukuStatus>

    fun refreshStatus(): ShizukuStatus

    fun isAvailable(): Boolean

    fun hasPermission(): Boolean

    suspend fun grantPrivileges(): PrivilegeGrantResult

    suspend fun grantSinglePrivilege(type: GrantCommandType): PrivilegeGrantResult

    fun openShizuku(): Boolean
}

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

/** Outcome of attempting to grant Klick'r privileged permissions via Shizuku or Wireless ADB. */
sealed interface PrivilegeGrantResult {

    data class Success(
        val stdout: String = "",
        val stderr: String = "",
        val exitCode: Int = 0,
    ) : PrivilegeGrantResult

    data object ShizukuNotInstalled : PrivilegeGrantResult

    data object ShizukuNotRunning : PrivilegeGrantResult

    data object ShizukuPermissionDenied : PrivilegeGrantResult

    data object NotificationPermissionDenied : PrivilegeGrantResult

    data class HyperOsSecurityBlocked(
        val guidance: String,
        val stdout: String = "",
        val stderr: String = "",
        val exitCode: Int? = null,
    ) : PrivilegeGrantResult

    data class Failed(
        val message: String,
        val stdout: String = "",
        val stderr: String = "",
        val exitCode: Int? = null,
    ) : PrivilegeGrantResult
}

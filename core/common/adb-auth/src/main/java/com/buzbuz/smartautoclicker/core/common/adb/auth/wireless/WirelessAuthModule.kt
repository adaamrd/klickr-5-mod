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
package com.buzbuz.smartautoclicker.core.common.adb.auth.wireless

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

import javax.inject.Singleton

/** Hilt bindings for the built-in Wireless Debugging pairing stack (Slice S2.3). */
@Module
@InstallIn(SingletonComponent::class)
abstract class WirelessAuthModule {

    @Binds
    @Singleton
    abstract fun bindWirelessAdbPrivilegeGranter(
        impl: WirelessAdbPrivilegeGranterImpl,
    ): WirelessAdbPrivilegeGranter

    @Binds
    @Singleton
    abstract fun bindWirelessAdbGateway(
        impl: LibAdbWirelessGateway,
    ): WirelessAdbGateway

    @Binds
    @Singleton
    abstract fun bindWirelessNsdDiscoveryGateway(
        impl: AdbNsdDiscovery,
    ): WirelessNsdDiscoveryGateway

    @Binds
    @Singleton
    abstract fun bindWirelessNotificationGateway(
        impl: AdbPairingNotificationHelper,
    ): WirelessNotificationGateway

    @Binds
    @Singleton
    abstract fun bindWirelessSettingsGateway(
        impl: AndroidWirelessSettingsGateway,
    ): WirelessSettingsGateway
}

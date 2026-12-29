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
package com.buzbuz.smartautoclicker.core.common.aiagent.di

import com.buzbuz.smartautoclicker.core.common.aiagent.agent.DefaultAgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.agent.DefaultLiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.agent.DefaultSnapshotToScenarioUseCase
import com.buzbuz.smartautoclicker.core.common.aiagent.api.HttpUrlConnectionAiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.bridge.LoopbackBridgeServer
import com.buzbuz.smartautoclicker.core.common.aiagent.capture.AndroidSilentScreenshotCapture
import com.buzbuz.smartautoclicker.core.common.aiagent.crypto.DataStoreAgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.crypto.KeystoreAgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SetOfMarkRenderer
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SilentScreenshotCapture
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SnapshotToScenarioUseCase
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshotter
import com.buzbuz.smartautoclicker.core.common.aiagent.routine.DefaultOfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.routine.DefaultRoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.som.AndroidSetOfMarkRenderer
import com.buzbuz.smartautoclicker.core.common.aiagent.tree.AndroidUiTreeSnapshotter

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

import javax.inject.Singleton

/** Hilt bindings for all `:core:common:ai-agent` services (`AgentOverlayLauncher` is bound in `:smartautoclicker`). */
@Module
@InstallIn(SingletonComponent::class)
abstract class AiAgentModule {

    @Binds
    @Singleton
    abstract fun bindSilentScreenshotCapture(
        impl: AndroidSilentScreenshotCapture,
    ): SilentScreenshotCapture

    @Binds
    @Singleton
    abstract fun bindUiTreeSnapshotter(
        impl: AndroidUiTreeSnapshotter,
    ): UiTreeSnapshotter

    @Binds
    @Singleton
    abstract fun bindSetOfMarkRenderer(
        impl: AndroidSetOfMarkRenderer,
    ): SetOfMarkRenderer

    @Binds
    @Singleton
    abstract fun bindRoutineJsonCodec(
        impl: DefaultRoutineJsonCodec,
    ): RoutineJsonCodec

    @Binds
    @Singleton
    abstract fun bindOfflineUiRoutineEngine(
        impl: DefaultOfflineUiRoutineEngine,
    ): OfflineUiRoutineEngine

    @Binds
    @Singleton
    abstract fun bindAgentConfigStore(
        impl: DataStoreAgentConfigStore,
    ): AgentConfigStore

    @Binds
    @Singleton
    abstract fun bindAgentSecretVault(
        impl: KeystoreAgentSecretVault,
    ): AgentSecretVault

    @Binds
    @Singleton
    abstract fun bindAiProviderClient(
        impl: HttpUrlConnectionAiProviderClient,
    ): AiProviderClient

    @Binds
    @Singleton
    abstract fun bindAgentServiceBridge(
        impl: DefaultAgentServiceBridge,
    ): AgentServiceBridge

    @Binds
    @Singleton
    abstract fun bindSnapshotToScenarioUseCase(
        impl: DefaultSnapshotToScenarioUseCase,
    ): SnapshotToScenarioUseCase

    @Binds
    @Singleton
    abstract fun bindLiveAiAgentController(
        impl: DefaultLiveAiAgentController,
    ): LiveAiAgentController

    @Binds
    @Singleton
    abstract fun bindLoopbackBridgeController(
        impl: LoopbackBridgeServer,
    ): LoopbackBridgeController
}

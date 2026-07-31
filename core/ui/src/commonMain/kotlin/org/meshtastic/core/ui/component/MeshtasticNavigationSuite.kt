/*
 * Copyright (c) 2026 Meshtastic LLC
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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.meshtastic.core.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.DeviceType
import androidx.navigation3.runtime.NavKey
import org.meshtastic.core.navigation.ContactsRoute
import org.meshtastic.core.navigation.MultiBackstack
import org.meshtastic.core.navigation.NodesRoute
import org.meshtastic.core.navigation.SettingsRoute
import org.meshtastic.core.navigation.TopLevelDestination
import org.meshtastic.core.navigation.replaceAll
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_nav_alerts
import org.meshtastic.core.resources.connected
import org.meshtastic.core.resources.connecting
import org.meshtastic.core.resources.device_sleeping
import org.meshtastic.core.resources.disconnected
import org.meshtastic.core.ui.navigation.icon
import org.meshtastic.core.ui.util.LocalOpenBipperAlertSend
import org.meshtastic.core.ui.viewmodel.UIViewModel

/**
 * Shared adaptive navigation shell using [NavigationSuiteScaffold].
 *
 * This implementation uses the [MultiBackstack] state holder to manage independent histories for each tab, aligning
 * with Navigation 3 best practices for state preservation during tab switching.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MeshtasticNavigationSuite(
    multiBackstack: MultiBackstack,
    uiViewModel: UIViewModel,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val connectionState by uiViewModel.connectionState.collectAsStateWithLifecycle()
    val unreadMessageCount by uiViewModel.unreadMessageCount.collectAsStateWithLifecycle()
    val selectedDevice by uiViewModel.currentDeviceAddressFlow.collectAsStateWithLifecycle()

    val adaptiveInfo = currentWindowAdaptiveInfoV2()

    val currentTabRoute = multiBackstack.currentTabRoute
    val topLevelDestination = TopLevelDestination.fromNavKey(currentTabRoute)
    val openAlertSend = remember(multiBackstack) { { openBipperAlertSend(multiBackstack) } }
    val isAlertSendSelected = multiBackstack.activeBackStack.lastOrNull() is SettingsRoute.BipperAlertSend

    val layoutType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(adaptiveInfo).coerceNavigationType()
    val showLabels = layoutType == NavigationSuiteType.NavigationRail

    CompositionLocalProvider(LocalOpenBipperAlertSend provides openAlertSend) {
        NavigationSuiteScaffold(
            modifier = modifier,
            layoutType = layoutType,
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { destination ->
                    val isSelected = destination == topLevelDestination && !isAlertSendSelected
                    item(
                        selected = isSelected,
                        onClick = { handleNavigation(destination, topLevelDestination, multiBackstack, uiViewModel) },
                        icon = {
                            NavigationIconContent(
                                destination = destination,
                                isSelected = isSelected,
                                connectionState = connectionState,
                                unreadMessageCount = unreadMessageCount,
                                selectedDevice = selectedDevice,
                                uiViewModel = uiViewModel,
                            )
                        },
                        label =
                        if (showLabels) {
                            { Text(stringResource(destination.label)) }
                        } else {
                            null
                        },
                    )

                    // Persistent Gaulix alert entry — always reachable from every tab.
                    if (destination == TopLevelDestination.Messages) {
                        item(
                            selected = isAlertSendSelected,
                            onClick = openAlertSend,
                            icon = {
                                TooltipBox(
                                    positionProvider =
                                    TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                                    tooltip = {
                                        PlainTooltip { Text(stringResource(Res.string.bipper_nav_alerts)) }
                                    },
                                    state = rememberTooltipState(),
                                ) {
                                    BipperAlertNavIcon(
                                        contentDescription = stringResource(Res.string.bipper_nav_alerts),
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            },
                            label =
                            if (showLabels) {
                                { Text(stringResource(Res.string.bipper_nav_alerts)) }
                            } else {
                                null
                            },
                        )
                    }
                }
            },
        ) {
            Row { content() }
        }
    }
}

/**
 * Opens Gestion des alertes on the **Settings** tab only.
 *
 * Never push Bipper routes onto the Messages stack — that hid Conversations (blank / wrong top
 * entry) when returning via the bottom-left Messages icon.
 */
fun openBipperAlertSend(multiBackstack: MultiBackstack) {
    clearStrayBipperRoutes(multiBackstack)

    val settingsRoute = TopLevelDestination.Settings.route
    if (multiBackstack.currentTabRoute != settingsRoute) {
        multiBackstack.navigateTopLevel(settingsRoute)
    }

    val settingsStack = multiBackstack.backStacks[settingsRoute] ?: return
    if (settingsStack.lastOrNull() is SettingsRoute.BipperAlertSend) return
    settingsStack.add(SettingsRoute.BipperAlertSend)
}

/** Drop Bipper screens accidentally left on Messages / other tabs. */
private fun clearStrayBipperRoutes(multiBackstack: MultiBackstack) {
    TopLevelDestination.entries.forEach { dest ->
        if (dest == TopLevelDestination.Settings) return@forEach
        val stack = multiBackstack.backStacks[dest.route] ?: return@forEach
        while (stack.lastOrNull().isBipperSettingsRoute()) {
            stack.removeLastOrNull()
        }
    }
}

private fun NavKey?.isBipperSettingsRoute(): Boolean =
    this is SettingsRoute.BipperAlertSend ||
        this is SettingsRoute.BipperConfig ||
        this is SettingsRoute.BipperReport

/**
 * Caps [NavigationSuiteType] so that expanded/extra-large widths still use a NavigationRail instead of promoting to a
 * permanent NavigationDrawer.
 */
private fun NavigationSuiteType.coerceNavigationType(): NavigationSuiteType = when (this) {
    NavigationSuiteType.NavigationDrawer -> NavigationSuiteType.NavigationRail
    else -> this
}

private fun handleNavigation(
    destination: TopLevelDestination,
    topLevelDestination: TopLevelDestination?,
    multiBackstack: MultiBackstack,
    uiViewModel: UIViewModel,
) {
    val isRepress = destination == topLevelDestination
    if (isRepress) {
        val currentKey = multiBackstack.activeBackStack.lastOrNull()
        when (destination) {
            TopLevelDestination.Nodes -> {
                val onNodesList = currentKey is NodesRoute.Nodes
                if (!onNodesList) {
                    multiBackstack.navigateTopLevel(destination.route)
                } else {
                    uiViewModel.emitScrollToTopEvent(ScrollToTopEvent.NodesTabPressed)
                }
            }

            TopLevelDestination.Messages -> {
                // Clear any Bipper overlay, then land on Conversations root.
                clearStrayBipperRoutes(multiBackstack)
                val onConversationsList =
                    multiBackstack.activeBackStack.lastOrNull() is ContactsRoute.Contacts
                if (!onConversationsList) {
                    multiBackstack.navigateTopLevel(destination.route)
                } else {
                    uiViewModel.emitScrollToTopEvent(ScrollToTopEvent.ConversationsTabPressed)
                }
            }

            else -> {
                if (currentKey != destination.route) {
                    multiBackstack.navigateTopLevel(destination.route)
                }
            }
        }
    } else {
        multiBackstack.navigateTopLevel(destination.route)
        if (destination == TopLevelDestination.Messages) {
            clearStrayBipperRoutes(multiBackstack)
            val messagesStack = multiBackstack.backStacks[destination.route]
            // Stack may be empty if it only contained a stray Bipper route.
            if (messagesStack != null && messagesStack.isEmpty()) {
                messagesStack.replaceAll(listOf(destination.route))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavigationIconContent(
    destination: TopLevelDestination,
    isSelected: Boolean,
    connectionState: ConnectionState,
    unreadMessageCount: Int,
    selectedDevice: String?,
    uiViewModel: UIViewModel,
) {
    val isConnectionsRoute = destination == TopLevelDestination.Connect

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip {
                Text(
                    if (isConnectionsRoute) {
                        when (connectionState) {
                            ConnectionState.Connected -> stringResource(Res.string.connected)
                            ConnectionState.Connecting -> stringResource(Res.string.connecting)
                            ConnectionState.DeviceSleep -> stringResource(Res.string.device_sleeping)
                            ConnectionState.Disconnected -> stringResource(Res.string.disconnected)
                        }
                    } else {
                        stringResource(destination.label)
                    },
                )
            }
        },
        state = rememberTooltipState(),
    ) {
        if (isConnectionsRoute) {
            AnimatedConnectionsNavIcon(
                connectionState = connectionState,
                deviceType = DeviceType.fromAddress(selectedDevice ?: "NoDevice"),
                meshActivityFlow = uiViewModel.meshActivity,
            )
        } else {
            BadgedBox(
                badge = {
                    if (destination == TopLevelDestination.Messages) {
                        var lastNonZeroCount by remember { mutableIntStateOf(unreadMessageCount) }
                        if (unreadMessageCount > 0) {
                            lastNonZeroCount = unreadMessageCount
                        }
                        AnimatedVisibility(
                            visible = unreadMessageCount > 0,
                            enter = scaleIn() + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                        ) {
                            Badge { Text(lastNonZeroCount.toString()) }
                        }
                    }
                },
            ) {
                Crossfade(isSelected, label = "BottomBarIcon") { isSelectedState ->
                    Icon(
                        imageVector = vectorResource(destination.icon),
                        contentDescription = stringResource(destination.label),
                        tint = if (isSelectedState) colorScheme.primary else LocalContentColor.current,
                    )
                }
            }
        }
    }
}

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
package org.meshtastic.feature.settings.bipper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.bipper_report_category_adrasec
import org.meshtastic.core.resources.bipper_report_category_crise
import org.meshtastic.core.resources.bipper_report_category_empty
import org.meshtastic.core.resources.bipper_report_category_meteo
import org.meshtastic.core.resources.bipper_report_category_routes
import org.meshtastic.core.resources.bipper_report_category_sdis
import org.meshtastic.core.resources.bipper_report_category_secourisme
import org.meshtastic.core.resources.bipper_report_category_status
import org.meshtastic.core.resources.bipper_report_hint_waypoint
import org.meshtastic.core.resources.bipper_report_page_title
import org.meshtastic.core.resources.bipper_report_submit
import org.meshtastic.core.ui.component.MainAppBar

/** Standalone route (deep link) — prefer the Signalement tab inside GerMaCrise. */
@Composable
fun BipperReportScreen(viewModel: BipperReportViewModel, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            MainAppBar(
                title = stringResource(Res.string.bipper_report_page_title),
                canNavigateUp = true,
                onNavigateUp = onBack,
                ourNode = null,
                showNodeChip = false,
                actions = {},
                onClickChip = {},
            )
        },
    ) { padding ->
        BipperReportTab(viewModel = viewModel, modifier = Modifier.padding(padding))
    }
}

/** Content embedded as first tab of GerMaCrise. */
@Composable
fun BipperReportTab(viewModel: BipperReportViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val types = state.typesInCategory
    val columns = 4

    Column(
        modifier = modifier.padding(8.dp).verticalScroll(rememberScrollState()).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Column(
                modifier = Modifier.padding(3.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_routes),
                        selected = state.category == BipperReportCategory.ROUTES,
                        onClick = { viewModel.setCategory(BipperReportCategory.ROUTES) },
                        modifier = Modifier.weight(1f),
                    )
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_status),
                        selected = state.category == BipperReportCategory.STATUS,
                        onClick = { viewModel.setCategory(BipperReportCategory.STATUS) },
                        modifier = Modifier.weight(1f),
                    )
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_sdis),
                        selected = state.category == BipperReportCategory.SDIS,
                        onClick = { viewModel.setCategory(BipperReportCategory.SDIS) },
                        modifier = Modifier.weight(1f),
                    )
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_meteo),
                        selected = state.category == BipperReportCategory.METEO,
                        onClick = { viewModel.setCategory(BipperReportCategory.METEO) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_secourisme),
                        selected = state.category == BipperReportCategory.SECOURISME,
                        onClick = { viewModel.setCategory(BipperReportCategory.SECOURISME) },
                        modifier = Modifier.weight(1f),
                    )
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_crise),
                        selected = state.category == BipperReportCategory.CRISE,
                        onClick = { viewModel.setCategory(BipperReportCategory.CRISE) },
                        modifier = Modifier.weight(1f),
                    )
                    CategoryChip(
                        label = stringResource(Res.string.bipper_report_category_adrasec),
                        selected = state.category == BipperReportCategory.ADRASEC,
                        onClick = { viewModel.setCategory(BipperReportCategory.ADRASEC) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (types.isEmpty()) {
            Text(
                text = stringResource(Res.string.bipper_report_category_empty),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
        } else {
            types.chunked(columns).forEach { rowTypes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    rowTypes.forEach { type ->
                        ReportTypeIconButton(
                            type = type,
                            selected = state.type == type,
                            onClick = { viewModel.setType(type) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowTypes.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Text(
            text = stringResource(Res.string.bipper_report_hint_waypoint),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = viewModel::send,
            enabled = state.canSend,
            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
            contentPadding = ButtonDefaults.ContentPadding,
        ) {
            Text(
                text = "${state.type.emoji}  ${stringResource(Res.string.bipper_report_submit)}",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 28.dp),
        shape = RoundedCornerShape(6.dp),
        color =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (selected) 1.dp else 0.dp,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp).fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color =
            if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ReportTypeIconButton(
    type: BipperReportType,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val border =
        if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp, max = 64.dp),
        shape = RoundedCornerShape(6.dp),
        color =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = border,
        tonalElevation = if (selected) 1.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text = type.emoji, fontSize = 16.sp)
            Text(
                text = type.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

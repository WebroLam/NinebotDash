// Copyright (c) 2026 Fancy (zyfzsi) <https://github.com/zyfzsi/NinebotDash>
// SPDX-License-Identifier: GPL-3.0-only
// Licensed under the GNU General Public License v3.0 with additional terms under Section 7 (see NOTICE).

package com.zyfzsi.ninebotdash.ui

import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zyfzsi.ninebotdash.core.navigation.ExternalRouteImporter
import com.zyfzsi.ninebotdash.core.navigation.NavigationManeuver
import com.zyfzsi.ninebotdash.core.navigation.NavigationPOI
import com.zyfzsi.ninebotdash.core.navigation.NavigationStatus
import com.zyfzsi.ninebotdash.core.navigation.NavigationTravelMode
import com.zyfzsi.ninebotdash.core.navigation.VoiceAnnounceDensity
import com.zyfzsi.ninebotdash.service.DashboardRuntime
import com.zyfzsi.ninebotdash.service.DashboardUiState
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private enum class QuickPlaceTarget(val title: String) { HOME("家"), WORK("单位"), FAVORITE("收藏") }

/**
 * 「投屏导航」一级 Tab（Android）。
 *
 * 搜索、地点联想、路线方案与确认开始导航全部复用 DashboardRuntime 现有的
 * searchNavigationSuggestions / searchNavigationPlaces / previewNavigationRoutes /
 * confirmCandidateRouteSelection 流程；仅新增家 / 单位 / 收藏的本地存储与入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationTabPage(
    state: DashboardUiState,
    runtime: DashboardRuntime,
    onRequestLocationPermissions: () -> Unit,
    onOpenThemesTab: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current

    var searchMode by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var lastSubmittedQuery by remember { mutableStateOf("") }
    var lastSuggestedQuery by remember { mutableStateOf("") }
    var pickerTarget by remember { mutableStateOf<QuickPlaceTarget?>(null) }
    var showFavorites by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var importLinkInput by remember { mutableStateOf("") }
    var localImportError by remember { mutableStateOf<String?>(null) }
    var keyDraft by remember { mutableStateOf("") }
    var showKeyPlain by remember { mutableStateOf(false) }
    var expandKeySection by remember { mutableStateOf(!state.amapKeyConfigured) }

    val routeFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        localImportError = null
        val fileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "route.gpx"
        val maxBytes = ExternalRouteImporter.MAX_IMPORT_FILE_BYTES
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return@runCatching ByteArray(maxBytes + 1)
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }.getOrNull()
        if (bytes == null) localImportError = "无法读取所选路线文件，重试一次"
        else {
            onRequestLocationPermissions()
            runtime.importExternalRouteFile(bytes, fileName)
        }
    }

    // Search debounce — mirrors NavigationSheet.kt so both entries share one code path.
    LaunchedEffect(searchMode, searchQuery, state.amapKeyConfigured) {
        if (!searchMode) return@LaunchedEffect
        val cleaned = searchQuery.trim()
        if (cleaned.isEmpty()) {
            lastSubmittedQuery = ""
            lastSuggestedQuery = ""
            runtime.cancelNavigationSearch(clearResults = true)
            return@LaunchedEffect
        }
        if (!state.amapKeyConfigured || cleaned.length < 2) {
            lastSuggestedQuery = ""
            runtime.cancelNavigationSearch(clearResults = false)
            return@LaunchedEffect
        }
        if (cleaned == lastSubmittedQuery) return@LaunchedEffect
        delay(380L)
        lastSuggestedQuery = cleaned
        runtime.searchNavigationSuggestions(cleaned)
    }

    // ---- casting status strip ----
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (state.isStreamingToNinebot) DashColors.Green else DashColors.TextTertiary))
            Spacer(Modifier.width(7.dp))
            Text(
                if (state.isStreamingToNinebot) "投屏中" else "未投屏",
                color = DashColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp
            )
            if (state.isStreamingToNinebot) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "${state.dashboardModel.shortBadge} · ${state.streamStats.currentFps.roundToInt()} FPS",
                    color = DashColors.TextTertiary,
                    fontSize = 11.5.sp
                )
            }
            Spacer(Modifier.weight(1f))
            Surface(
                color = DashColors.CardSurfaceHigh,
                shape = DashShapes.Pill,
                modifier = Modifier.clip(DashShapes.Pill).clickable(onClick = onOpenThemesTab)
            ) {
                Text(
                    state.activeThemeDescriptor.displayName,
                    color = DashColors.Cyan,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // ---- search pill / search mode ----
        if (!searchMode) {
            Surface(
                color = DashColors.CardSurface,
                shape = DashShapes.Pill,
                border = BorderStroke(1.dp, DashColors.CardBorder),
                modifier = Modifier.fillMaxWidth().clip(DashShapes.Pill).clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    searchMode = true
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = DashColors.TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "搜索目的地、街道或粘贴高德链接",
                        color = DashColors.TextTertiary,
                        fontSize = 13.5.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { q ->
                        searchQuery = q
                        if (q.trim().isNotEmpty() && state.navCandidateDestination != null) {
                            runtime.clearNavigationCandidates()
                        }
                        if (q.trim().isNotEmpty() && state.navErrorMessage != null) {
                            runtime.clearNavigationMessages()
                        }
                    },
                    singleLine = true,
                    placeholder = { Text("搜索目的地、街道或粘贴高德链接") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = DashColors.Cyan) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                searchQuery = ""
                                lastSubmittedQuery = ""
                                runtime.cancelNavigationSearch(clearResults = true)
                            }) { Icon(Icons.Default.Close, contentDescription = "清除", tint = DashColors.TextSecondary) }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val q = searchQuery.trim()
                        if (q.isNotEmpty()) {
                            if (ExternalRouteImporter.looksLikeExternalRouteLink(q)) {
                                runtime.importExternalRouteText(q, openSheet = false)
                            } else if (state.amapKeyConfigured) {
                                lastSubmittedQuery = q
                                runtime.clearNavigationCandidates()
                                runtime.searchNavigationPlaces(q)
                            }
                        }
                        focusManager.clearFocus()
                    }),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    focusManager.clearFocus()
                    searchMode = false
                    searchQuery = ""
                    lastSubmittedQuery = ""
                    runtime.cancelNavigationSearch(clearResults = true)
                }) {
                    Text("取消", color = DashColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }
            }
            if (!state.amapKeyConfigured && searchQuery.trim().length >= 2) {
                Text("请先在下方配置高德地图 Key，才能搜索地点并规划路线", color = DashColors.Amber, fontSize = 12.sp)
            }
            if (state.isSearchingNavPoi) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DashColors.Cyan)
                    Spacer(Modifier.width(8.dp))
                    Text("正在搜索…", color = DashColors.TextSecondary, fontSize = 12.5.sp)
                }
            }
            state.navErrorMessage?.let { err -> Text(err, color = DashColors.Red, fontSize = 12.5.sp) }
            state.navInfoMessage?.let { info -> Text(info, color = DashColors.Green, fontSize = 12.5.sp) }

            if (state.navSearchResults.isNotEmpty() && state.navCandidateDestination == null) {
                DashCard {
                    Text(
                        "搜索结果（点击查看路线方案）",
                        color = DashColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    state.navSearchResults.forEachIndexed { idx, poi ->
                        if (idx > 0) HorizontalDividerLine()
                        PoiResultRow(
                            poi = poi,
                            enabled = !state.isPlanningNavRoute && !state.isLoadingCandidateRoutes,
                            isRecent = false,
                            onClick = {
                                focusManager.clearFocus()
                                onRequestLocationPermissions()
                                runtime.previewNavigationRoutes(poi)
                            }
                        )
                    }
                }
            } else if (state.navRecentDestinations.isNotEmpty() && searchQuery.isBlank() && state.navCandidateDestination == null) {
                DashCard {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("最近目的地", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { runtime.clearRecentNavDestinations() }) {
                            Text("清空", color = DashColors.TextTertiary, fontSize = 11.5.sp)
                        }
                    }
                    state.navRecentDestinations.forEachIndexed { idx, poi ->
                        if (idx > 0) HorizontalDividerLine()
                        PoiResultRow(
                            poi = poi,
                            enabled = state.amapKeyConfigured && !state.isPlanningNavRoute && !state.isLoadingCandidateRoutes,
                            isRecent = true,
                            onClick = {
                                focusManager.clearFocus()
                                onRequestLocationPermissions()
                                runtime.previewNavigationRoutes(poi)
                            }
                        )
                    }
                }
            } else if (searchQuery.trim().length >= 2 &&
                (lastSubmittedQuery == searchQuery.trim() || lastSuggestedQuery == searchQuery.trim()) &&
                !state.isSearchingNavPoi && state.navCandidateDestination == null && !state.isImportingExternalRoute
            ) {
                EmptySearchCard(
                    onImportLink = {
                        val link = searchQuery.trim()
                        if (ExternalRouteImporter.looksLikeExternalRouteLink(link)) {
                            runtime.importExternalRouteText(link, openSheet = false)
                        } else {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val pasted = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (pasted.isNotEmpty() && ExternalRouteImporter.looksLikeExternalRouteLink(pasted)) {
                                runtime.importExternalRouteText(pasted, openSheet = false)
                            } else {
                                localImportError = "剪贴板里没有可用的高德路线链接"
                            }
                        }
                    },
                    onPickQuick = { pickerTarget = QuickPlaceTarget.FAVORITE }
                )
                localImportError?.let { Text(it, color = DashColors.Amber, fontSize = 12.sp) }
            }
        }

        if (!searchMode) {
            state.navErrorMessage?.let { err -> Text(err, color = DashColors.Red, fontSize = 12.5.sp) }
            state.navInfoMessage?.let { info -> Text(info, color = DashColors.Green, fontSize = 12.5.sp) }
        }

        // ---- candidate routes (shared section) ----
        if (state.navCandidateDestination != null || state.isImportingExternalRoute) {
            NavRouteOptionsSection(
                state = state,
                onDismiss = {
                    focusManager.clearFocus()
                },
                onTravelModeChange = { runtime.setNavTravelMode(it) },
                onClearCandidateRoutes = { runtime.clearNavigationCandidates() },
                onRemoveCandidateWaypoint = { idx -> runtime.removeCandidateWaypoint(idx) },
                onIncludeImportedOriginAsWaypoint = { runtime.includeImportedOriginAsFirstWaypoint() },
                onSelectCandidateRoute = { idx -> runtime.selectCandidateRoute(idx) },
                onConfirmCandidateRoute = {
                    onRequestLocationPermissions()
                    val confirmed = runtime.confirmCandidateRouteSelection(autoSwitchTheme = true)
                    if (confirmed) {
                        focusManager.clearFocus()
                        searchMode = false
                        searchQuery = ""
                        lastSubmittedQuery = ""
                        lastSuggestedQuery = ""
                    }
                    confirmed
                }
            )
        }

        // ---- active navigation ----
        if (state.isNavigationActive) {
            ActiveNavigationCard(state = state, onStop = { confirmStop = true })
        }

        // ---- quick navigation ----
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("快捷导航", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(
                "编辑",
                color = DashColors.Cyan,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                modifier = Modifier.clickable {
                    if (state.navFavoritePlaces.isNotEmpty()) showFavorites = true
                    else pickerTarget = QuickPlaceTarget.FAVORITE
                }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            QuickPlaceChip(
                icon = Icons.Default.Home,
                label = "家",
                sub = state.navHomePlace?.let { it.name.ifEmpty { it.subtitle } } ?: "点击设置",
                onClick = {
                    val home = state.navHomePlace
                    if (home == null) pickerTarget = QuickPlaceTarget.HOME
                    else {
                        onRequestLocationPermissions()
                        runtime.previewNavigationRoutes(home)
                    }
                },
                modifier = Modifier.weight(1f)
            )
            QuickPlaceChip(
                icon = Icons.Default.Work,
                label = "单位",
                sub = state.navWorkPlace?.let { it.name.ifEmpty { it.subtitle } } ?: "点击设置",
                onClick = {
                    val work = state.navWorkPlace
                    if (work == null) pickerTarget = QuickPlaceTarget.WORK
                    else {
                        onRequestLocationPermissions()
                        runtime.previewNavigationRoutes(work)
                    }
                },
                modifier = Modifier.weight(1f)
            )
            QuickPlaceChip(
                icon = Icons.Default.Star,
                label = "收藏",
                sub = if (state.navFavoritePlaces.isEmpty()) "暂无" else "${state.navFavoritePlaces.size} 个地点",
                onClick = {
                    if (state.navFavoritePlaces.isEmpty()) pickerTarget = QuickPlaceTarget.FAVORITE
                    else showFavorites = true
                },
                modifier = Modifier.weight(1f)
            )
        }

        // ---- recent destinations ----
        if (!searchMode && state.navRecentDestinations.isNotEmpty() && state.navCandidateDestination == null) {
            DashCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("最近目的地", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { runtime.clearRecentNavDestinations() }) {
                        Text("清空", color = DashColors.TextTertiary, fontSize = 11.5.sp)
                    }
                }
                state.navRecentDestinations.forEachIndexed { idx, poi ->
                    if (idx > 0) HorizontalDividerLine()
                    PoiResultRow(
                        poi = poi,
                        enabled = state.amapKeyConfigured && !state.isPlanningNavRoute && !state.isLoadingCandidateRoutes,
                        isRecent = true,
                        onClick = {
                            onRequestLocationPermissions()
                            runtime.previewNavigationRoutes(poi)
                        }
                    )
                }
            }
        }

        // ---- import route ----
        DashCard {
            Text("导入已有路线", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = importLinkInput,
                onValueChange = { importLinkInput = it; localImportError = null },
                label = { Text("粘贴高德分享链接（如 surl.amap.com/…）") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = DashColors.Cyan) },
                trailingIcon = {
                    if (importLinkInput.isNotEmpty()) {
                        IconButton(onClick = { importLinkInput = ""; localImportError = null }) {
                            Icon(Icons.Default.Close, contentDescription = "清除", tint = DashColors.TextSecondary)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val text = importLinkInput.trim()
                    if (text.isEmpty()) localImportError = "请先粘贴高德路线链接或选择 GPX / KML 文件"
                    else {
                        onRequestLocationPermissions()
                        runtime.importExternalRouteText(text)
                    }
                }),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val typed = importLinkInput.trim()
                        if (typed.isNotEmpty()) {
                            onRequestLocationPermissions()
                            runtime.importExternalRouteText(typed)
                            return@Button
                        }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val pasted = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                        if (pasted.isEmpty()) {
                            localImportError = "剪贴板为空，请先复制高德路线链接"
                        } else {
                            importLinkInput = pasted
                            onRequestLocationPermissions()
                            runtime.importExternalRouteText(pasted)
                        }
                    },
                    enabled = !state.isImportingExternalRoute && !state.isLoadingCandidateRoutes,
                    colors = ButtonDefaults.buttonColors(containerColor = DashColors.Cyan, contentColor = DashColors.OnCyan),
                    modifier = Modifier.weight(1.25f)
                ) {
                    if (state.isImportingExternalRoute) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = DashColors.OnCyan)
                    } else {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(if (importLinkInput.trim().isEmpty()) "粘贴剪贴板导入" else "解析链接导入", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        routeFileLauncher.launch(
                            arrayOf(
                                "application/gpx+xml",
                                "application/vnd.google-earth.kml+xml",
                                "application/xml",
                                "text/xml",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    enabled = !state.isImportingExternalRoute && !state.isLoadingCandidateRoutes,
                    modifier = Modifier.weight(0.95f)
                ) {
                    Icon(Icons.Default.Description, contentDescription = null, tint = DashColors.Cyan, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("GPX / KML", color = DashColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
            localImportError?.let { err ->
                Spacer(Modifier.height(6.dp))
                Text(err, color = DashColors.Red, fontSize = 12.sp)
            }
        }

        // ---- travel mode plus quick toggles ----
        DashCard {
            Text("出行方式", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            ChipRow(
                options = listOf(
                    NavigationTravelMode.ELECTROBIKE to "电动车",
                    NavigationTravelMode.BICYCLING to "自行车",
                    NavigationTravelMode.MOTORCYCLE to "摩托车"
                ),
                selected = state.navTravelMode,
                onSelect = { runtime.setNavTravelMode(it) }
            )
            Spacer(Modifier.height(10.dp))
            QuickToggleRow(
                options = listOf(
                    QuickToggle("语音播报", state.navVoiceEnabled) { runtime.setNavVoiceEnabled(it) },
                    QuickToggle("简易大箭头", state.navSimpleModeEnabled) { runtime.setNavSimpleModeEnabled(it) },
                    QuickToggle("北向朝上", state.navNorthUp) { runtime.setNavNorthUpEnabled(it) }
                )
            )
        }

        // ---- tail: quick places settings ----
        SectionHeader("快捷地点与收藏")
        GroupCard {
            ListRow(
                title = "家",
                subtitle = state.navHomePlace?.let { it.name.ifEmpty { it.subtitle } } ?: "尚未设置",
                icon = Icons.Default.Home,
                onClick = { pickerTarget = QuickPlaceTarget.HOME }
            ) {
                Text(
                    if (state.navHomePlace == null) "设置" else "更换",
                    color = DashColors.Cyan,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
            RowDivider()
            ListRow(
                title = "单位",
                subtitle = state.navWorkPlace?.let { it.name.ifEmpty { it.subtitle } } ?: "尚未设置",
                icon = Icons.Default.Work,
                onClick = { pickerTarget = QuickPlaceTarget.WORK }
            ) {
                Text(
                    if (state.navWorkPlace == null) "设置" else "更换",
                    color = DashColors.Cyan,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
            RowDivider()
            state.navFavoritePlaces.forEach { fav ->
                ListRow(
                    title = fav.name.ifEmpty { "收藏地点" },
                    subtitle = fav.subtitle,
                    icon = Icons.Default.Star,
                    iconTint = DashColors.Amber,
                    onClick = {
                        onRequestLocationPermissions()
                        runtime.previewNavigationRoutes(fav)
                    }
                ) {
                    TextButton(onClick = { runtime.removeNavFavoritePlace(fav.id) }) {
                        Text("移除", color = DashColors.Red, fontSize = 12.sp)
                    }
                }
                RowDivider()
            }
            ListRow(
                title = "＋ 添加收藏地点",
                subtitle = "从搜索或最近目的地中选择并保存",
                icon = Icons.Default.Star,
                iconTint = DashColors.Amber,
                onClick = { pickerTarget = QuickPlaceTarget.FAVORITE }
            )
        }

        // ---- tail: route & display preferences ----
        SectionHeader("路线与显示偏好")
        GroupCard {
            if (state.navTravelMode == NavigationTravelMode.MOTORCYCLE) {
                SwitchRow(
                    title = "摩托车避开高速",
                    subtitle = "默认不走高速公路、优先国道/省道并支持长途跨城算路",
                    checked = state.navMotorcycleAvoidHighway,
                    onCheckedChange = { runtime.setNavMotorcycleAvoidHighway(it) }
                )
                RowDivider()
            }
            SwitchRow(
                title = "简易导航模式",
                subtitle = "仅显示超大转向箭头与剩余距离，适合小屏或强光下快速查看",
                checked = state.navSimpleModeEnabled,
                onCheckedChange = { runtime.setNavSimpleModeEnabled(it) }
            )
            RowDivider()
            SwitchRow(
                title = "显示暗黑街道底图",
                subtitle = if (state.navSimpleModeEnabled) "关闭简易导航模式后可显示街道底图"
                else "联网时加载暗黑风格实时街道底图，断网或信号弱时自动切换为路线图",
                checked = state.navDarkMapBackdropEnabled,
                enabled = !state.navSimpleModeEnabled,
                onCheckedChange = { runtime.setNavDarkMapBackdropEnabled(it) }
            )
            RowDivider()
            SwitchRow(
                title = "北向朝上",
                subtitle = if (state.navNorthUp) "地图固定正北朝上，自车箭头随实际骑行方向旋转"
                else "车头朝上（默认）：地图随骑行方向旋转，前进方向始终朝上",
                checked = state.navNorthUp,
                onCheckedChange = { runtime.setNavNorthUpEnabled(it) }
            )
        }

        // ---- tail: voice settings ----
        SectionHeader("导航语音播报")
        GroupCard {
            SwitchRow(
                title = "语音播报",
                subtitle = "转向与到达提示，默认关闭",
                checked = state.navVoiceEnabled,
                onCheckedChange = { runtime.setNavVoiceEnabled(it) }
            )
            if (state.navVoiceEnabled) {
                RowDivider()
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("播报音量", color = DashColors.TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Text("${(state.navVoiceVolume * 100).toInt()}%", color = DashColors.Cyan, fontSize = 12.sp)
                    }
                    Slider(
                        value = state.navVoiceVolume,
                        onValueChange = { runtime.setNavVoiceVolume(it) },
                        valueRange = 0.3f..1.0f
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("播报语速", color = DashColors.TextSecondary, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Text(String.format(Locale.US, "%.2fx", state.navVoiceRate * 2f), color = DashColors.Cyan, fontSize = 12.sp)
                    }
                    Slider(
                        value = state.navVoiceRate,
                        onValueChange = { runtime.setNavVoiceRate(it) },
                        valueRange = 0.42f..0.60f
                    )
                    Text("播报密度", color = DashColors.TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        VoiceAnnounceDensity.entries.forEach { density ->
                            val selected = state.navVoiceDensity == density
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) DashColors.Cyan.copy(alpha = 0.18f) else Color.Transparent)
                                    .clickable { runtime.setNavVoiceDensity(density) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    density.displayName,
                                    color = if (selected) DashColors.Cyan else DashColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(state.navVoiceDensity.summary, color = DashColors.TextSecondary, fontSize = 11.5.sp)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { runtime.playNavVoiceSample() }, modifier = Modifier.padding(0.dp)) {
                        Text("试听播报", color = DashColors.Cyan, fontSize = 13.sp)
                    }
                }
            }
        }

        // ---- tail: Amap key ----
        SectionHeader("高德地图 Key")
        GroupCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandKeySection = !expandKeySection }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = DashColors.Cyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("高德地图 Key 配置", color = DashColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                    Text(if (expandKeySection) "收起" else "展开", color = DashColors.TextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (state.amapKeyConfigured) "已配置（${state.amapKeyMasked}）" else "尚未配置，点击展开填写",
                    color = if (state.amapKeyConfigured) DashColors.Green else DashColors.Amber,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            if (expandKeySection) {
                RowDivider(startInset = 16.dp)
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("粘贴您的高德地图 Key") },
                        singleLine = true,
                        visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                                Text(if (showKeyPlain) "隐藏" else "显示", color = DashColors.TextSecondary, fontSize = 11.5.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                runtime.saveAndValidateAmapKey(keyDraft) { ok ->
                                    if (ok) {
                                        keyDraft = ""
                                        expandKeySection = false
                                    }
                                }
                            },
                            enabled = keyDraft.trim().isNotEmpty() && !state.isValidatingAmapKey,
                            colors = ButtonDefaults.buttonColors(containerColor = DashColors.Cyan, contentColor = DashColors.OnCyan),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isValidatingAmapKey) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = DashColors.OnCyan)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (state.isValidatingAmapKey) "验证中…" else "保存并验证 Key", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        if (state.amapKeyConfigured) {
                            OutlinedButton(onClick = {
                                runtime.clearAmapKey()
                                keyDraft = ""
                            }) {
                                Text("清除", color = DashColors.Red, fontSize = 12.5.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onOpenUrl("https://console.amap.com/dev/key/app") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("打开高德开放平台控制台", color = DashColors.Cyan, fontSize = 12.5.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    // ---- sheets / dialogs ----
    if (pickerTarget != null) {
        val target = pickerTarget!!
        NavPlacePickerSheet(
            target = target,
            state = state,
            onSearchSuggestions = { runtime.searchNavigationSuggestions(it) },
            onSearchPlaces = { runtime.searchNavigationPlaces(it) },
            onClearSearch = { clear -> runtime.cancelNavigationSearch(clearResults = clear) },
            onDismiss = {
                runtime.cancelNavigationSearch(clearResults = false)
                pickerTarget = null
                localImportError = null
            },
            onPick = { poi ->
                val sanitized = poi.copy(distanceMeters = null)
                when (target) {
                    QuickPlaceTarget.HOME -> runtime.setNavHomePlace(sanitized)
                    QuickPlaceTarget.WORK -> runtime.setNavWorkPlace(sanitized)
                    QuickPlaceTarget.FAVORITE -> runtime.addNavFavoritePlace(sanitized)
                }
                runtime.cancelNavigationSearch(clearResults = false)
                pickerTarget = null
            }
        )
    }

    if (showFavorites) {
        ModalBottomSheet(
            onDismissRequest = { showFavorites = false },
            containerColor = DashColors.BgObsidian
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("收藏地点", color = DashColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(bottom = 4.dp))
                state.navFavoritePlaces.forEach { fav ->
                    ListRow(
                        title = fav.name.ifEmpty { "收藏地点" },
                        subtitle = fav.subtitle,
                        icon = Icons.Default.Star,
                        iconTint = DashColors.Amber,
                        onClick = {
                            showFavorites = false
                            onRequestLocationPermissions()
                            runtime.previewNavigationRoutes(fav)
                        }
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            containerColor = DashColors.CardSurfaceHigh,
            title = { Text("结束导航？", fontWeight = FontWeight.SemiBold) },
            text = { Text("结束当前导航并停止语音播报。") },
            confirmButton = {
                TextButton(onClick = {
                    runtime.stopNavigation()
                    confirmStop = false
                }) { Text("结束", color = DashColors.Red, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text("继续导航", color = DashColors.TextSecondary) }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Local building blocks
// ---------------------------------------------------------------------------

private data class QuickToggle(val label: String, val checked: Boolean, val onCheckedChange: (Boolean) -> Unit)

@Composable
private fun QuickToggleRow(options: List<QuickToggle>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { opt ->
            val shape = RoundedCornerShape(14.dp)
            Surface(
                color = if (opt.checked) DashColors.Cyan.copy(alpha = 0.14f) else DashColors.CardSurfaceHigh,
                shape = shape,
                border = BorderStroke(
                    1.dp,
                    if (opt.checked) DashColors.Cyan.copy(alpha = 0.55f) else DashColors.CardBorder
                ),
                modifier = Modifier.weight(1f).clip(shape).clickable { opt.onCheckedChange(!opt.checked) }
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
                    Text(
                        opt.label,
                        color = if (opt.checked) DashColors.Cyan else DashColors.TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 24.dp, height = 14.dp)
                            .clip(DashShapes.Pill)
                            .background(if (opt.checked) DashColors.Cyan else DashColors.TextTertiary.copy(alpha = 0.45f))
                    ) {
                        Box(
                            modifier = Modifier
                                .align(if (opt.checked) Alignment.CenterEnd else Alignment.CenterStart)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPlaceChip(
    icon: ImageVector,
    label: String,
    sub: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        color = DashColors.CardSurface,
        shape = shape,
        border = BorderStroke(1.dp, DashColors.CardBorder),
        modifier = modifier.clip(shape).clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(DashColors.CyanMuted),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = DashColors.Cyan, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(7.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, color = DashColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                Text(sub, color = DashColors.TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HorizontalDividerLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(DashColors.Separator))
}

@Composable
private fun EmptySearchCard(onImportLink: () -> Unit, onPickQuick: () -> Unit) {
    DashCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(64.dp).clip(CircleShape).background(DashColors.CardSurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = DashColors.TextSecondary, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text("未找到相关地点", color = DashColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                "试试更短的关键词，或直接粘贴高德链接导入路线",
                color = DashColors.TextTertiary,
                fontSize = 11.5.sp
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onImportLink, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, tint = DashColors.Cyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("粘贴高德链接导入路线", color = DashColors.Cyan, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onPickQuick, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Star, contentDescription = null, tint = DashColors.Amber, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("从「家 / 单位 / 收藏」中选择", color = DashColors.Cyan, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ActiveNavigationCard(state: DashboardUiState, onStop: () -> Unit) {
    val nav = state.navHudState
    DashCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("导航中", color = DashColors.Cyan, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            Text(
                nav.destinationName.ifEmpty { "目的地" },
                color = DashColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                maneuverGlyph(nav.maneuver),
                color = DashColors.Cyan,
                fontWeight = FontWeight.Bold,
                fontSize = 46.sp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (nav.nextTurnDistanceMeters >= 1000.0) String.format(Locale.US, "%.1f 公里", nav.nextTurnDistanceMeters / 1000.0)
                    else "${max(10, (nav.nextTurnDistanceMeters / 10.0).roundToInt() * 10)} 米",
                    color = DashColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 36.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    nav.instructionText.ifEmpty { nav.nextRoadName }.ifEmpty { state.navigationSummaryLine },
                    color = DashColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(DashShapes.Pill).background(DashColors.CardSurfaceHigh)) {
            val prog = nav.routeProgress.toFloat().coerceIn(0f, 1f).let { if (it <= 0f) 0.001f else it }
            Box(
                Modifier
                    .fillMaxWidth(prog)
                    .height(6.dp)
                    .clip(DashShapes.Pill)
                    .background(DashColors.Cyan)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (nav.remainingDistanceMeters >= 1000.0) String.format(Locale.US, "剩余 %.1f km", nav.remainingDistanceMeters / 1000.0)
                else "剩余 ${nav.remainingDistanceMeters.roundToInt()} m",
                color = DashColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "约 ${formatTabDuration(nav.remainingDurationSeconds)}",
                color = DashColors.TextSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.weight(1f))
            if (nav.status == NavigationStatus.REROUTING) {
                Text("已偏航 · 重新规划中", color = DashColors.Amber, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onStop,
            colors = ButtonDefaults.buttonColors(containerColor = DashColors.Red, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("结束导航", fontWeight = FontWeight.Bold)
        }
    }
}

private fun maneuverGlyph(m: NavigationManeuver): String = when (m) {
    NavigationManeuver.LEFT, NavigationManeuver.SLIGHT_LEFT, NavigationManeuver.SHARP_LEFT -> "↰"
    NavigationManeuver.RIGHT, NavigationManeuver.SLIGHT_RIGHT, NavigationManeuver.SHARP_RIGHT -> "↱"
    NavigationManeuver.U_TURN -> "↺"
    NavigationManeuver.ROUNDABOUT -> "↻"
    NavigationManeuver.ARRIVE -> "⚑"
    else -> "↑"
}

private fun formatTabDuration(seconds: Double): String {
    val mins = max(1, kotlin.math.ceil(max(0.0, seconds) / 60.0).toInt())
    return if (mins >= 60) "${mins / 60}小时${mins % 60}分" else "${mins}分钟"
}

// ---------------------------------------------------------------------------
// Picker sheet: reuses the same search entry points as NavigationSheet.
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavPlacePickerSheet(
    target: QuickPlaceTarget,
    state: DashboardUiState,
    onSearchSuggestions: (String) -> Unit,
    onSearchPlaces: (String) -> Unit,
    onClearSearch: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onPick: (NavigationPOI) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var lastSubmitted by remember { mutableStateOf("") }

    LaunchedEffect(query, state.amapKeyConfigured) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) {
            lastSubmitted = ""
            onClearSearch(true)
            return@LaunchedEffect
        }
        if (!state.amapKeyConfigured || cleaned.length < 2) {
            onClearSearch(false)
            return@LaunchedEffect
        }
        if (cleaned == lastSubmitted) return@LaunchedEffect
        delay(380L)
        onSearchSuggestions(cleaned)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DashColors.BgObsidian
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                when (target) {
                    QuickPlaceTarget.HOME -> "设置「家」"
                    QuickPlaceTarget.WORK -> "设置「单位」"
                    QuickPlaceTarget.FAVORITE -> "添加收藏地点"
                },
                color = DashColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text("搜索地点或从最近目的地中选择", color = DashColors.TextTertiary, fontSize = 11.5.sp)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("输入地点名称，如 望京SOHO") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = DashColors.Cyan) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; lastSubmitted = ""; onClearSearch(true) }) {
                            Icon(Icons.Default.Close, contentDescription = "清除", tint = DashColors.TextSecondary)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    val q = query.trim()
                    if (q.isNotEmpty()) {
                        lastSubmitted = q
                        onSearchPlaces(q)
                    }
                }),
                modifier = Modifier.fillMaxWidth()
            )
            if (state.isSearchingNavPoi) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = DashColors.Cyan)
                    Spacer(Modifier.width(8.dp))
                    Text("正在搜索…", color = DashColors.TextSecondary, fontSize = 12.sp)
                }
            }
            if (query.trim().length >= 2 && state.navSearchResults.isNotEmpty()) {
                Text("搜索结果", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                state.navSearchResults.forEachIndexed { idx, poi ->
                    if (idx > 0) HorizontalDividerLine()
                    PoiResultRow(poi = poi, enabled = true, isRecent = false) { onPick(poi) }
                }
            }
            if (state.navRecentDestinations.isNotEmpty() && query.isBlank() && lastSubmitted.isBlank()) {
                Text("最近目的地", color = DashColors.TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                state.navRecentDestinations.forEachIndexed { idx, poi ->
                    if (idx > 0) HorizontalDividerLine()
                    PoiResultRow(poi = poi, enabled = true, isRecent = true) { onPick(poi) }
                }
            }
            if (query.trim().length >= 2 && lastSubmitted == query.trim() && !state.isSearchingNavPoi && state.navSearchResults.isEmpty()) {
                Text("未找到相关地点，换个关键词试试", color = DashColors.TextTertiary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

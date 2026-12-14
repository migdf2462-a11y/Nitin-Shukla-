package com.example.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.prefs.MayaUserSettings
import com.example.ui.MayaRoutes
import com.example.ui.components.resolveOrbColors
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.mayaSurface
import com.example.voice.VoiceUiState
import kotlinx.coroutines.launch

private data class DrawerNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val tag: String,
)

@Composable
fun MayaShell(
    currentRoute: String,
    settings: MayaUserSettings,
    unreadNotices: Int,
    voiceState: VoiceUiState,
    onNavigate: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onMicClick: () -> Unit,
    onLockNow: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val isBottomTab = currentRoute in MayaRoutes.bottomTabs

    val coreItems = listOf(
        DrawerNavItem(MayaRoutes.HOME, stringResource(R.string.nav_home), Icons.Rounded.Home, "drawer_home"),
        DrawerNavItem(MayaRoutes.MAYA_HOME, stringResource(R.string.nav_maya_home), Icons.Rounded.Widgets, "drawer_maya_home"),
        DrawerNavItem(MayaRoutes.GOD_MODE, "God Mode", Icons.Rounded.Bolt, "drawer_god_mode"),
        DrawerNavItem(MayaRoutes.VOICE_GUARDIAN, "Voice Guardian", Icons.Rounded.Security, "drawer_voice_guardian"),
        DrawerNavItem(MayaRoutes.WALLPAPER_MODE, "Wallpaper Mode", Icons.Rounded.Wallpaper, "drawer_wallpaper_mode"),
        DrawerNavItem(MayaRoutes.VIBES, stringResource(R.string.nav_vibes), Icons.Rounded.AutoAwesome, "drawer_vibes"),
    )
    val productivityItems = listOf(
        DrawerNavItem(MayaRoutes.MARKETS, stringResource(R.string.nav_markets), Icons.Rounded.ShowChart, "drawer_markets"),
        DrawerNavItem(MayaRoutes.MARKETING, stringResource(R.string.nav_marketing), Icons.Rounded.Campaign, "drawer_marketing"),
        DrawerNavItem(MayaRoutes.DOCUMENTS, stringResource(R.string.nav_documents), Icons.Rounded.Description, "drawer_documents"),
        DrawerNavItem(MayaRoutes.MY_PICTURES, stringResource(R.string.nav_my_pictures), Icons.Rounded.Image, "drawer_my_pictures"),
        DrawerNavItem(MayaRoutes.CODE_PROJECTS, stringResource(R.string.nav_code_projects), Icons.Rounded.Code, "drawer_code_projects"),
        DrawerNavItem(MayaRoutes.TERMINAL, stringResource(R.string.nav_terminal), Icons.Rounded.Terminal, "drawer_terminal"),
        DrawerNavItem(MayaRoutes.GAMES, stringResource(R.string.nav_games), Icons.Rounded.SportsEsports, "drawer_games"),
        DrawerNavItem(MayaRoutes.BROWSER, stringResource(R.string.nav_browser), Icons.Rounded.Public, "drawer_browser"),
        DrawerNavItem(MayaRoutes.WHITEBOARD, stringResource(R.string.nav_whiteboard), Icons.Rounded.Brush, "drawer_whiteboard"),
        DrawerNavItem(MayaRoutes.ACCESSIBILITY, stringResource(R.string.nav_accessibility), Icons.Rounded.AccessibilityNew, "drawer_a11y"),
    )
    val systemItems = listOf(
        DrawerNavItem(MayaRoutes.SETTINGS, stringResource(R.string.nav_settings), Icons.Rounded.Settings, "drawer_settings"),
        DrawerNavItem(MayaRoutes.MAYA_RULES, stringResource(R.string.nav_maya_rules), Icons.Rounded.Rule, "drawer_maya_rules"),
        DrawerNavItem(MayaRoutes.PC_HUB, stringResource(R.string.nav_pc_hub), Icons.Rounded.Devices, "drawer_pc_hub"),
    )
    val otherItems = listOf(
        DrawerNavItem(MayaRoutes.NOTICES, stringResource(R.string.nav_notices), Icons.Rounded.Notifications, "drawer_notices"),
        DrawerNavItem(MayaRoutes.PRIVACY, stringResource(R.string.nav_privacy), Icons.Rounded.Security, "drawer_privacy"),
        DrawerNavItem(MayaRoutes.ABOUT, stringResource(R.string.nav_about), Icons.Rounded.Info, "drawer_about"),
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isBottomTab,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(290.dp),
                drawerContainerColor = palette.backgroundAlt,
                drawerContentColor = palette.textPrimary,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.maya_logo),
                            contentDescription = stringResource(R.string.cd_maya_logo),
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Maya",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "${settings.persona.replaceFirstChar { it.uppercase() }} · All features unlocked",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.primary,
                            )
                        }
                    }

                    HorizontalDivider(color = palette.border.copy(alpha = 0.6f))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        coreItems.forEach { item ->
                            DrawerRow(item, currentRoute == item.route) {
                                scope.launch { drawerState.close() }
                                onNavigate(item.route)
                            }
                        }

                        DrawerSectionLabel(stringResource(R.string.drawer_section_productivity))
                        productivityItems.forEach { item ->
                            DrawerRow(item, currentRoute == item.route) {
                                scope.launch { drawerState.close() }
                                onNavigate(item.route)
                            }
                        }

                        DrawerSectionLabel(stringResource(R.string.drawer_section_system))
                        systemItems.forEach { item ->
                            DrawerRow(item, currentRoute == item.route) {
                                scope.launch { drawerState.close() }
                                onNavigate(item.route)
                            }
                        }
                        if (settings.appLockEnabled && settings.appLockPin.isNotBlank()) {
                            DrawerRow(
                                item = DrawerNavItem("lock_now", "Lock Maya Now", Icons.Rounded.Lock, "drawer_lock_now"),
                                selected = false,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    onLockNow()
                                },
                            )
                        }

                        DrawerSectionLabel(stringResource(R.string.drawer_section_other))
                        otherItems.forEach { item ->
                            DrawerRow(item, currentRoute == item.route) {
                                scope.launch { drawerState.close() }
                                onNavigate(item.route)
                            }
                        }
                    }

                    HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        },
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(palette.background, palette.backgroundEnd)
                    )
                ),
        ) {
            val useRail = maxWidth >= 720.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && isBottomTab) {
                    NavigationRail(
                        containerColor = palette.surface.copy(alpha = 0.92f),
                        contentColor = palette.textPrimary,
                        modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("rail_menu_button"),
                        ) {
                            Icon(Icons.Rounded.Menu, contentDescription = stringResource(R.string.cd_open_drawer))
                        }
                        Spacer(Modifier.height(16.dp))
                        listOf(
                            Triple(MayaRoutes.HOME, stringResource(R.string.nav_home), Icons.Rounded.Home),
                            Triple(MayaRoutes.SCANNER, stringResource(R.string.nav_scan), Icons.Rounded.CenterFocusStrong),
                            Triple(MayaRoutes.MEMORIES, stringResource(R.string.nav_memories), Icons.Rounded.Psychology),
                            Triple(MayaRoutes.CHAT, stringResource(R.string.nav_chat), Icons.AutoMirrored.Rounded.Chat),
                        ).forEach { (route, label, icon) ->
                            NavigationRailItem(
                                selected = currentRoute == route,
                                onClick = { onNavigate(route) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        MayaTopBar(
                            currentRoute = currentRoute,
                            isBottomTab = isBottomTab,
                            persona = settings.persona,
                            unreadNotices = unreadNotices,
                            onMenuOrBack = {
                                if (isBottomTab) {
                                    scope.launch { drawerState.open() }
                                } else {
                                    onNavigateBack()
                                }
                            },
                            onOpenNotices = { onNavigate(MayaRoutes.NOTICES) },
                            onOpenSettings = { onNavigate(MayaRoutes.SETTINGS) },
                        )
                    },
                    bottomBar = {
                        if (!useRail && isBottomTab) {
                            MayaFloatingBottomBar(
                                currentRoute = currentRoute,
                                voiceState = voiceState,
                                persona = settings.persona,
                                orbHueTheme = settings.orbHueTheme,
                                onSelectTab = onNavigate,
                                onMicClick = onMicClick,
                            )
                        }
                    },
                ) { innerPadding ->
                    content(Modifier.fillMaxSize().padding(innerPadding))
                }
            }
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    val palette = LocalMayaTheme.current.palette
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = palette.textSecondary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun DrawerRow(
    item: DrawerNavItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) palette.primary.copy(alpha = 0.16f) else Color.Transparent)
            .testTag(item.tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = if (selected) palette.primary else palette.textSecondary,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = item.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) palette.primary else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MayaTopBar(
    currentRoute: String,
    isBottomTab: Boolean,
    persona: String,
    unreadNotices: Int,
    onMenuOrBack: () -> Unit,
    onOpenNotices: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    val title = routeTitle(currentRoute, persona)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .mayaSurface(cornerRadiusDp = 16f)
                .testTag(if (isBottomTab) "top_menu_button" else "top_back_button")
                .clickable(role = Role.Button, onClick = onMenuOrBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isBottomTab) Icons.Rounded.Menu else Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(if (isBottomTab) R.string.cd_open_drawer else R.string.cd_back),
                tint = palette.textPrimary,
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .mayaSurface(cornerRadiusDp = 16f)
                .testTag("top_notices_button")
                .clickable(role = Role.Button, onClick = onOpenNotices),
            contentAlignment = Alignment.Center,
        ) {
            BadgedBox(
                badge = {
                    if (unreadNotices > 0) {
                        Badge(containerColor = palette.primary, contentColor = Color.White) {
                            Text(unreadNotices.coerceAtMost(9).toString())
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Notifications,
                    contentDescription = stringResource(R.string.cd_notifications),
                    tint = palette.textPrimary,
                )
            }
        }

        if (currentRoute != MayaRoutes.HOME) {
            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .mayaSurface(cornerRadiusDp = 16f)
                    .testTag("top_settings_button")
                    .clickable(role = Role.Button, onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = palette.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun MayaFloatingBottomBar(
    currentRoute: String,
    voiceState: VoiceUiState,
    persona: String,
    orbHueTheme: String,
    onSelectTab: (String) -> Unit,
    onMicClick: () -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    val (orbPrimary, orbSecondary) = remember(persona, orbHueTheme, palette.primary) {
        resolveOrbColors(persona, orbHueTheme, palette.primary)
    }
    val isActiveVoice = voiceState is VoiceUiState.Listening || voiceState is VoiceUiState.Speaking

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .mayaSurface(cornerRadiusDp = 28f, elevated = true)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomTabItem(
                label = stringResource(R.string.nav_home),
                icon = Icons.Rounded.Home,
                selected = currentRoute == MayaRoutes.HOME,
                tag = "bottom_tab_home",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(MayaRoutes.HOME) },
            )
            BottomTabItem(
                label = stringResource(R.string.nav_scan),
                icon = Icons.Rounded.CenterFocusStrong,
                selected = currentRoute == MayaRoutes.SCANNER,
                tag = "bottom_tab_scanner",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(MayaRoutes.SCANNER) },
            )
            Spacer(Modifier.width(72.dp))
            BottomTabItem(
                label = stringResource(R.string.nav_memories),
                icon = Icons.Rounded.Psychology,
                selected = currentRoute == MayaRoutes.MEMORIES,
                tag = "bottom_tab_memories",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(MayaRoutes.MEMORIES) },
            )
            BottomTabItem(
                label = stringResource(R.string.nav_chat),
                icon = Icons.AutoMirrored.Rounded.Chat,
                selected = currentRoute == MayaRoutes.CHAT,
                tag = "bottom_tab_chat",
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(MayaRoutes.CHAT) },
            )
        }

        // Elevated center Orb Mic FAB (only animates while actively listening/speaking to keep idle frames zero-cost)
        CenterMicFab(
            isActiveVoice = isActiveVoice,
            orbPrimary = orbPrimary,
            orbSecondary = orbSecondary,
            errorColor = palette.error,
            warningColor = palette.warning,
            onMicClick = onMicClick,
        )
    }
}

@Composable
private fun CenterMicFab(
    isActiveVoice: Boolean,
    orbPrimary: Color,
    orbSecondary: Color,
    errorColor: Color,
    warningColor: Color,
    onMicClick: () -> Unit,
) {
    val pulseState = if (isActiveVoice) {
        val pulseTransition = rememberInfiniteTransition(label = "mic_pulse")
        pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.10f,
            animationSpec = infiniteRepeatable(
                animation = tween(550),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "mic_scale",
        )
    } else {
        null
    }

    Box(
        modifier = Modifier
            .padding(bottom = 14.dp)
            .size(64.dp)
            .graphicsLayer {
                val s = pulseState?.value ?: 1f
                scaleX = s
                scaleY = s
            }
            .shadow(10.dp, CircleShape, ambientColor = orbPrimary, spotColor = orbPrimary)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = if (isActiveVoice) {
                        listOf(errorColor, warningColor)
                    } else {
                        listOf(orbPrimary, orbSecondary)
                    }
                )
            )
            .border(2.dp, Color.White.copy(alpha = 0.65f), CircleShape)
            .testTag("bottom_center_mic_button")
            .clickable(role = Role.Button, onClick = onMicClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isActiveVoice) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = stringResource(R.string.cd_mic_orb),
            tint = Color.White,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun BottomTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    val tint by animateColorAsState(
        targetValue = if (selected) palette.primary else palette.textSecondary,
        label = "tab_tint",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .testTag(tag)
            .clickable(role = Role.Tab, onClick = onClick),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

private fun routeTitle(route: String, persona: String): String = when (route) {
    MayaRoutes.HOME -> persona.replaceFirstChar { it.uppercase() }
    MayaRoutes.SCANNER -> "Scanner"
    MayaRoutes.MEMORIES -> "Memories"
    MayaRoutes.CHAT -> "Chat"
    MayaRoutes.MAYA_HOME -> "Maya Home"
    MayaRoutes.GOD_MODE -> "God Mode"
    MayaRoutes.VOICE_GUARDIAN -> "Voice Guardian"
    MayaRoutes.WALLPAPER_MODE -> "Wallpaper Mode"
    MayaRoutes.VIBES -> "Vibes"
    MayaRoutes.MARKETS -> "Markets"
    MayaRoutes.MARKETING -> "Marketing"
    MayaRoutes.DOCUMENTS -> "Documents"
    MayaRoutes.MY_PICTURES -> "Images"
    MayaRoutes.CODE_PROJECTS -> "Coding"
    MayaRoutes.TERMINAL -> "Terminal"
    MayaRoutes.GAMES -> "Games"
    MayaRoutes.GAME_CHESS -> "Chess"
    MayaRoutes.GAME_LUDO -> "Ludo"
    MayaRoutes.GAME_CARROM -> "Carrom"
    MayaRoutes.GAME_SNAKES -> "Snakes & Ladders"
    MayaRoutes.BROWSER -> "Maya's Browser"
    MayaRoutes.WHITEBOARD -> "Whiteboard"
    MayaRoutes.ACCESSIBILITY -> "Accessibility"
    MayaRoutes.SETTINGS -> "Settings"
    MayaRoutes.MAYA_RULES -> "Maya Rules"
    MayaRoutes.PC_HUB -> "PC ⇄ Phone"
    MayaRoutes.SETTINGS_THEME -> "Theme"
    MayaRoutes.SETTINGS_APPEARANCE -> "Appearance & Orb"
    MayaRoutes.SETTINGS_MAYA -> "Persona & Language"
    MayaRoutes.SETTINGS_PERSONAL -> "About You"
    MayaRoutes.SETTINGS_VOICE -> "Voice Engine"
    MayaRoutes.SETTINGS_SUBAGENTS -> "Sub-Agents"
    MayaRoutes.SETTINGS_BEHAVIOUR -> "Behaviour"
    MayaRoutes.SETTINGS_BACKUP -> "Backup & Restore"
    MayaRoutes.SETTINGS_GUARDIAN -> "Guardian & Safety"
    MayaRoutes.SETTINGS_SOS -> "Emergency SOS"
    MayaRoutes.SETTINGS_APP_LOCK -> "App Lock"
    MayaRoutes.PERMISSIONS -> "Permissions"
    MayaRoutes.NOTICES -> "Notifications"
    MayaRoutes.PRIVACY -> "Privacy Policy"
    MayaRoutes.ABOUT -> "About Maya"
    else -> "Maya"
}

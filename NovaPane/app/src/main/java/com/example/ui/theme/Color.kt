package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Dark Theme — Option A: Neon Graphite & Emerald
val GraphiteBg = Color(0xFF0E1116)
val GraphiteSurface = Color(0xFF12171E)
val GraphiteSurfaceHigh = Color(0xFF161B22)
val GraphiteSurfaceVariant = Color(0xFF1E252E)
val GraphiteBorder = Color(0xFF21262D)

val EmeraldPrimary = Color(0xFF10B981)
val EmeraldOnPrimary = Color(0xFF022C22)
val EmeraldContainer = Color(0xFF0A3628)
val EmeraldOnContainer = Color(0xFFA7F3D0)

val TealSecondary = Color(0xFF2DD4BF)
val TealOnSecondary = Color(0xFF042F2E)
val TealContainer = Color(0xFF0D3B36)
val TealOnContainer = Color(0xFF99F6E4)

val SkyTertiary = Color(0xFF38BDF8)
val SkyContainer = Color(0xFF0E344D)
val SkyOnContainer = Color(0xFFBAE6FD)

val RoseError = Color(0xFFF43F5E)
val RoseContainer = Color(0xFF471224)
val EmeraldSuccess = Color(0xFF10B981)
val AmberWarning = Color(0xFFF59E0B)
val AmberContainerDark = Color(0xFF3A270D)

val DarkTextPrimary = Color(0xFFE6EDF3)
val DarkTextSecondary = Color(0xFFA6B1C0)
val DarkTextMuted = Color(0xFF8B949E)

// Light Theme — Crisp Alabaster Slate & Deep Emerald
val PaperBg = Color(0xFFF2F5F4)
val PaperSurface = Color(0xFFFFFFFF)
val PaperSurfaceHigh = Color(0xFFF8FAFA)
val PaperSurfaceVariant = Color(0xFFE4EAE8)
val PaperBorder = Color(0xFFD0D9D5)

val EmeraldPrimaryLight = Color(0xFF059669)
val EmeraldContainerLight = Color(0xFFD1FAE5)
val EmeraldOnContainerLight = Color(0xFF064E3B)

val TealSecondaryLight = Color(0xFF0D9488)
val TealContainerLight = Color(0xFFCCFBF1)
val TealOnContainerLight = Color(0xFF134E4A)

val SkyTertiaryLight = Color(0xFF0284C7)
val SkyContainerLight = Color(0xFFE0F2FE)
val SkyOnContainerLight = Color(0xFF0C4A6E)

val LightTextPrimary = Color(0xFF0F172A)
val LightTextSecondary = Color(0xFF475569)
val LightTextMuted = Color(0xFF64748B)

@Immutable
data class NovaColors(
    val panelActiveBg: Color,
    val panelInactiveBg: Color,
    val panelActiveBorder: Color,
    val panelInactiveBorder: Color,
    val panelActiveHeader: Color,
    val panelInactiveHeader: Color,
    val folderTint: Color,
    val inactiveFolderTint: Color,
    val folderTileBg: Color,
    val inactiveFolderTileBg: Color,
    val apkTint: Color,
    val archiveTint: Color,
    val codeTint: Color,
    val configTint: Color,
    val dbTint: Color,
    val mediaTint: Color,
    val docTint: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val mutedText: Color,
    val selectedRowBg: Color,
    val toolbarBg: Color,
    val menuSurface: Color,
    val codeBg: Color,
    val codeKeyword: Color,
    val codeString: Color,
    val codeNumber: Color,
    val codeComment: Color,
    val codeTag: Color,
    val divider: Color,
    val isDark: Boolean
)

val DarkNovaColors = NovaColors(
    panelActiveBg = Color(0xFF12171E),
    panelInactiveBg = Color(0xFF0C0F14),
    panelActiveBorder = Color(0xFF10B981),
    panelInactiveBorder = Color(0xFF21262D),
    panelActiveHeader = Color(0xFF161B22),
    panelInactiveHeader = Color(0xFF10141A),
    folderTint = Color(0xFF10B981),
    inactiveFolderTint = Color(0xFF64748B),
    folderTileBg = Color(0xFF122620),
    inactiveFolderTileBg = Color(0xFF171E27),
    apkTint = Color(0xFF34D399),
    archiveTint = Color(0xFFFB923C),
    codeTint = Color(0xFF38BDF8),
    configTint = Color(0xFFF59E0B),
    dbTint = Color(0xFFA855F7),
    mediaTint = Color(0xFFF472B6),
    docTint = Color(0xFF2DD4BF),
    success = EmeraldSuccess,
    successContainer = EmeraldContainer,
    warning = AmberWarning,
    warningContainer = AmberContainerDark,
    danger = RoseError,
    dangerContainer = RoseContainer,
    mutedText = DarkTextMuted,
    selectedRowBg = Color(0xFF0E2F25),
    toolbarBg = Color(0xFF161B22),
    menuSurface = Color(0xFF1A212B),
    codeBg = Color(0xFF0B0E13),
    codeKeyword = Color(0xFF38BDF8),
    codeString = Color(0xFF34D399),
    codeNumber = Color(0xFFFBBF24),
    codeComment = Color(0xFF6E7681),
    codeTag = Color(0xFFA855F7),
    divider = Color(0xFF21262D),
    isDark = true
)

val LightNovaColors = NovaColors(
    panelActiveBg = Color(0xFFFFFFFF),
    panelInactiveBg = Color(0xFFEDF2F0),
    panelActiveBorder = Color(0xFF059669),
    panelInactiveBorder = Color(0xFFD0D9D5),
    panelActiveHeader = Color(0xFFFFFFFF),
    panelInactiveHeader = Color(0xFFE7EEEC),
    folderTint = Color(0xFF059669),
    inactiveFolderTint = Color(0xFF64748B),
    folderTileBg = Color(0xFFD1FAE5),
    inactiveFolderTileBg = Color(0xFFE2E8F0),
    apkTint = Color(0xFF059669),
    archiveTint = Color(0xFFEA580C),
    codeTint = Color(0xFF0284C7),
    configTint = Color(0xFFD97706),
    dbTint = Color(0xFF7C3AED),
    mediaTint = Color(0xFFDB2777),
    docTint = Color(0xFF0D9488),
    success = Color(0xFF059669),
    successContainer = Color(0xFFD1FAE5),
    warning = Color(0xFFD97706),
    warningContainer = Color(0xFFFEF3C7),
    danger = Color(0xFFE11D48),
    dangerContainer = Color(0xFFFFE4E6),
    mutedText = LightTextMuted,
    selectedRowBg = Color(0xFFD1FAE5),
    toolbarBg = Color(0xFFFFFFFF),
    menuSurface = Color(0xFFFFFFFF),
    codeBg = Color(0xFFF8FAFC),
    codeKeyword = Color(0xFF0369A1),
    codeString = Color(0xFF047857),
    codeNumber = Color(0xFFB45309),
    codeComment = Color(0xFF64748B),
    codeTag = Color(0xFF6D28D9),
    divider = Color(0xFFD0D9D5),
    isDark = false
)

val LocalNovaColors = staticCompositionLocalOf { DarkNovaColors }

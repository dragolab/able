package com.dragolabs.able.feature.home

import androidx.annotation.StringRes
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WhereToVote
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.ui.graphics.vector.ImageVector
import com.dragolabs.able.core.model.ToolId

/**
 * Icon and short label of every tool as a Home quick-action tile (HOME-002). Home cannot depend
 * on the Tools feature, so the mapping lives here; icons match the Tools hub where possible.
 */
internal data class QuickToolPresentation(val icon: ImageVector, @param:StringRes val labelRes: Int)

@Suppress("DEPRECATION") // AddToHomeScreen: the AutoMirrored variant is not needed for this icon.
internal fun ToolId.quickTool(): QuickToolPresentation = when (this) {
    ToolId.TORCH -> QuickToolPresentation(Icons.Rounded.FlashlightOn, R.string.home_tool_torch)
    ToolId.HOTSPOT -> QuickToolPresentation(Icons.Rounded.WifiTethering, R.string.home_tool_hotspot)
    ToolId.STORAGE -> QuickToolPresentation(Icons.Rounded.SdStorage, R.string.home_tool_storage)
    ToolId.MEMORY -> QuickToolPresentation(Icons.Rounded.Memory, R.string.home_tool_memory)
    ToolId.SCREEN_LOCK -> QuickToolPresentation(Icons.Rounded.Lock, R.string.home_tool_lock)
    ToolId.ACTIVITY_LAUNCHER -> QuickToolPresentation(Icons.Rounded.Apps, R.string.home_tool_activities)
    ToolId.SHORTCUT_MAKER -> QuickToolPresentation(Icons.Rounded.AddToHomeScreen, R.string.home_tool_shortcuts)
    ToolId.SYSTEM_TOGGLES -> QuickToolPresentation(Icons.Rounded.ToggleOn, R.string.home_tool_toggles)
    ToolId.SHELL -> QuickToolPresentation(Icons.Rounded.Terminal, R.string.home_tool_shell)
    ToolId.APP_LOCK -> QuickToolPresentation(Icons.Rounded.Fingerprint, R.string.home_tool_applock)
    ToolId.BUTTON_MAPPER -> QuickToolPresentation(Icons.Rounded.SmartButton, R.string.home_tool_buttons)
    ToolId.GPS -> QuickToolPresentation(Icons.Rounded.MyLocation, R.string.home_tool_gps)
    ToolId.FAKE_GPS -> QuickToolPresentation(Icons.Rounded.WhereToVote, R.string.home_tool_fakegps)
    ToolId.LEVEL -> QuickToolPresentation(Icons.Rounded.Balance, R.string.home_tool_level)
    ToolId.RULER -> QuickToolPresentation(Icons.Rounded.Straighten, R.string.home_tool_ruler)
    ToolId.COMPASS -> QuickToolPresentation(Icons.Rounded.Explore, R.string.home_tool_compass)
    ToolId.PRIVATE_DNS -> QuickToolPresentation(Icons.Rounded.Dns, R.string.home_tool_privatedns)
    ToolId.FOUNTAINS -> QuickToolPresentation(Icons.Rounded.WaterDrop, R.string.home_tool_fountains)
    ToolId.SPEEDTEST -> QuickToolPresentation(Icons.Rounded.Speed, R.string.home_tool_speedtest)
    ToolId.DOWNDETECTOR -> QuickToolPresentation(Icons.Rounded.CloudOff, R.string.home_tool_downdetector)
    ToolId.WALLET -> QuickToolPresentation(Icons.Rounded.CreditCard, R.string.home_tool_wallet)
    ToolId.WAKE_ON_LAN -> QuickToolPresentation(Icons.Rounded.PowerSettingsNew, R.string.home_tool_wol)
    ToolId.NFC_NOTE -> QuickToolPresentation(Icons.Rounded.Nfc, R.string.home_tool_nfcnote)
    ToolId.NETDIAG -> QuickToolPresentation(Icons.Rounded.Lan, R.string.home_tool_netdiag)
    ToolId.BARCODE -> QuickToolPresentation(Icons.Rounded.QrCodeScanner, R.string.home_tool_barcode)
    ToolId.NFC_TOOLS -> QuickToolPresentation(Icons.Rounded.Nfc, R.string.home_tool_nfctools)
    ToolId.GPS_TRACKS -> QuickToolPresentation(Icons.Rounded.Route, R.string.home_tool_gpstracks)
    ToolId.FOCUS -> QuickToolPresentation(Icons.Rounded.SelfImprovement, R.string.home_tool_focus)
    ToolId.TAP_ZONES -> QuickToolPresentation(Icons.Rounded.TouchApp, R.string.home_tool_tapzones)
    ToolId.OBD -> QuickToolPresentation(Icons.Rounded.DirectionsCar, R.string.home_tool_obd)
}

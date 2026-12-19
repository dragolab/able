package com.dragolabs.able.feature.tools.wol

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** NET-004 (light): Wake-on-LAN magic packets to saved devices. Quick SSH commands are v2. */
data class WolDevice(val name: String, val mac: String, val broadcast: String, val port: Int)

/** 6 x 0xFF followed by the MAC 16 times; null for a malformed MAC. */
internal fun magicPacket(mac: String): ByteArray? {
    val parts = mac.trim().split(':', '-')
    if (parts.size != 6) return null
    val bytes = parts.map { it.toIntOrNull(16)?.takeIf { v -> v in 0..255 && it.length == 2 }?.toByte() ?: return null }
    return ByteArray(6) { 0xFF.toByte() } + (1..16).flatMap { bytes }.toByteArray()
}

private const val PREFS = "able_wol"

private fun load(context: Context): List<WolDevice> = runCatching {
    val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("devices", "[]"))
    (0 until arr.length()).map { arr.getJSONObject(it).let { o -> WolDevice(o.getString("n"), o.getString("m"), o.getString("b"), o.getInt("p")) } }
}.getOrDefault(emptyList())

private fun save(context: Context, list: List<WolDevice>) {
    val arr = JSONArray()
    list.forEach { arr.put(JSONObject().put("n", it.name).put("m", it.mac).put("b", it.broadcast).put("p", it.port)) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("devices", arr.toString()).apply()
}

@Composable
fun WolRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devices = remember { mutableStateListOf<WolDevice>().apply { addAll(load(context)) } }
    var name by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var broadcast by remember { mutableStateOf("255.255.255.255") }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val badMac = stringResource(R.string.wol_bad_mac)
    val sentText = stringResource(R.string.wol_sent)
    val failText = stringResource(R.string.wol_failed)

    fun send(d: WolDevice) {
        val packet = magicPacket(d.mac) ?: run { message = StatusLevel.WARNING to badMac; return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    DatagramSocket().use { s ->
                        s.broadcast = true
                        s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(d.broadcast), d.port))
                    }
                }.isSuccess
            }
            message = if (ok) StatusLevel.SUCCESS to sentText.format(d.name) else StatusLevel.WARNING to failText
        }
    }

    AbleDetailScaffold(title = stringResource(R.string.tools_wol_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.wol_info_title), message = stringResource(R.string.wol_info_message))
                message?.let { (level, text) -> StatusBanner(level = level, title = text) }
                AbleCard(title = stringResource(R.string.wol_add), icon = Icons.Rounded.PowerSettingsNew) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.wol_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(mac, { mac = it }, label = { Text("MAC (AA:BB:CC:DD:EE:FF)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(broadcast, { broadcast = it }, label = { Text(stringResource(R.string.wol_broadcast)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    AbleButton(onClick = {
                        if (name.isBlank() || magicPacket(mac) == null) {
                            message = StatusLevel.WARNING to badMac
                        } else {
                            devices.add(WolDevice(name.trim(), mac.trim().uppercase(), broadcast.trim(), 9))
                            save(context, devices); name = ""; mac = ""; message = null
                        }
                    }) { Text(stringResource(R.string.wol_save)) }
                }
                devices.forEach { d ->
                    AbleCard(title = d.name, subtitle = "${d.mac} · ${d.broadcast}:${d.port}", icon = Icons.Rounded.PowerSettingsNew) {
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            AbleButton(onClick = { send(d) }) { Text(stringResource(R.string.wol_wake)) }
                            AbleTextButton(onClick = { devices.remove(d); save(context, devices) }) { Text(stringResource(R.string.wallet_delete)) }
                        }
                    }
                }
                if (devices.isEmpty()) Text(stringResource(R.string.wol_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

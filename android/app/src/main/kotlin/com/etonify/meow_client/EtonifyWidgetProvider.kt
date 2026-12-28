package com.etonify.meow_client

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.etonify.meow_client.singbox.MeowBoxService
import com.etonify.meow_client.singbox.NetworkServerProfile
import com.etonify.meow_client.singbox.RuntimeServiceModeResolver
import com.etonify.meow_client.singbox.SingboxController
import org.json.JSONObject

/**
 * Home-screen widget mirroring the Quick Settings tile: same icon, the
 * selected server name (or "Etonify"), and the On/Off/Starting subtitle.
 * A tap toggles the VPN/proxy runtime via [EtonifyWidgetToggleActivity].
 */
class EtonifyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = buildRemoteViews(context)
        for (appWidgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    companion object {
        private const val QUICK_TILE_LABEL_FILE = "quick_tile_label.txt"
        private const val TILE_LABEL = "Etonify"
        private const val MAX_LABEL_LENGTH = 18

        fun updateAll(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val component = ComponentName(appContext, EtonifyWidgetProvider::class.java)
                val views = buildRemoteViews(appContext)
                for (appWidgetId in manager.getAppWidgetIds(component)) {
                    manager.updateAppWidget(appWidgetId, views)
                }
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val mode = SingboxController.confirmedRuntimeMode()
            val active = mode == RuntimeServiceModeResolver.VPN ||
                mode == RuntimeServiceModeResolver.PROXY
            val pending = MeowBoxService.pendingRuntimeMode()
            val starting = !active && (pending == RuntimeServiceModeResolver.VPN ||
                pending == RuntimeServiceModeResolver.PROXY)

            val label = when {
                starting -> context.getString(R.string.quick_tile_starting)
                active -> formatActiveLabel(readActiveTileLabel(context)) ?: TILE_LABEL
                else -> TILE_LABEL
            }
            val subtitle = context.getString(
                if (active) R.string.quick_tile_on else R.string.quick_tile_off,
            )

            val views = RemoteViews(context.packageName, R.layout.widget_etonify)
            views.setImageViewResource(
                R.id.widget_icon,
                if (active) R.drawable.ic_meow_status_on else R.drawable.ic_meow_status_off,
            )
            views.setTextViewText(R.id.widget_label, label)
            views.setTextViewText(R.id.widget_state, subtitle)
            views.setInt(
                R.id.widget_label,
                "setTextColor",
                if (active) 0xFF174EA6.toInt() else 0xFF3C4043.toInt(),
            )
            views.setInt(
                R.id.widget_state,
                "setTextColor",
                if (active) 0xFF1A73E8.toInt() else 0xFF80868B.toInt(),
            )
            val toggleIntent = Intent(context, EtonifyWidgetToggleActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            return views
        }

        private fun formatActiveLabel(label: String?): String? {
            val normalized = label?.trim().orEmpty()
            if (normalized.isEmpty()) {
                return null
            }
            return if (normalized.length <= MAX_LABEL_LENGTH) {
                normalized
            } else {
                normalized.take(MAX_LABEL_LENGTH - 1).trimEnd() + "…"
            }
        }

        private fun readActiveTileLabel(context: Context): String? {
            SingboxController.networkTileLabel()?.let { return it }
            val persistedLabel = runCatching {
                val value = context.openFileInput(QUICK_TILE_LABEL_FILE)
                    .bufferedReader().use { it.readText() }
                value.trim().ifEmpty { null }
            }.getOrNull()
            if (persistedLabel != null) {
                return persistedLabel
            }

            val rawConfig = runCatching { MeowApplication.configFile.readText() }.getOrNull()
                ?: return null
            return runCatching {
                val root = JSONObject(rawConfig)
                val outbounds = root.optJSONArray("outbounds") ?: return@runCatching null
                for (index in 0 until outbounds.length()) {
                    val outbound = outbounds.optJSONObject(index) ?: continue
                    if (outbound.optString("type") != "selector" ||
                        outbound.optString("tag") != "select"
                    ) {
                        continue
                    }
                    val selected = outbound.optString("default").trim()
                    if (selected.isNotEmpty()) {
                        if (selected == "lowest") return@runCatching "Auto"
                        return@runCatching root.optJSONObject(
                            NetworkServerProfile.TILE_LABELS_CONFIG_KEY,
                        )?.optString(selected)?.takeIf(String::isNotBlank)
                            ?: root.optJSONObject(NetworkServerProfile.LABELS_CONFIG_KEY)
                                ?.optString(selected)?.takeIf(String::isNotBlank)
                            ?: selected
                    }
                }
                null
            }.getOrNull()
        }
    }
}

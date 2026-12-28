package com.etonify.meow_client

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.etonify.meow_client.singbox.MeowBoxService
import com.etonify.meow_client.singbox.MeowProbeService
import com.etonify.meow_client.singbox.MeowProxyService
import com.etonify.meow_client.singbox.MeowVpnService
import com.etonify.meow_client.singbox.RuntimeServiceModeResolver
import com.etonify.meow_client.singbox.SingboxController

/**
 * Shared start/stop logic for the home-screen widget.
 *
 * Mirrors MeowQuickSettingsTileService.onClick(): a tap stops the runtime
 * when it is active (or still starting), otherwise it starts the configured
 * VPN/proxy runtime, asking for the VPN consent first when needed. The app
 * UI is only opened when there is nothing to start (no config / no inbound).
 */
object EtonifyToggle {

    fun toggle(context: Context) {
        val app = context.applicationContext
        val activeMode = SingboxController.confirmedRuntimeMode() ?: MeowBoxService.pendingRuntimeMode()
        if (activeMode == RuntimeServiceModeResolver.PROBE) {
            openApp(app)
            return
        }
        val startQueued = MeowQuickSettingsTileService.queuedStart
            ?.let(SingboxController::isStartTokenCurrent) == true
        if (activeMode != null || startQueued) {
            stopRuntime(app)
            MeowQuickSettingsTileService.requestRefresh(app)
            return
        }

        val hasConfig = runCatching {
            MeowApplication.configFile.exists() && MeowApplication.configFile.readText().isNotBlank()
        }.getOrDefault(false)
        if (!hasConfig) {
            Toast.makeText(app, "No VPN config yet", Toast.LENGTH_SHORT).show()
            openApp(app)
            return
        }

        val targetMode = MeowQuickSettingsTileService.configuredMode()
        if (targetMode == null) {
            Toast.makeText(app, "No VPN or proxy inbound enabled", Toast.LENGTH_SHORT).show()
            openApp(app)
            return
        }
        if (targetMode == RuntimeServiceModeResolver.VPN) {
            val vpnPrepareIntent = VpnService.prepare(app)
            if (vpnPrepareIntent != null) {
                val token = SingboxController.nextStartToken("widget_permission")
                app.startActivity(
                    Intent(app, QuickTileVpnPermissionActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(QuickTileVpnPermissionActivity.START_TOKEN, token),
                )
                return
            }
        }

        startRuntime(app, targetMode)
    }

    private fun stopRuntime(context: Context) {
        val stopToken = SingboxController.recordExternalStop("widget_stop")
        MeowBoxService.requestStopAll("widget_stop")
        Handler(Looper.getMainLooper()).postDelayed({
            SingboxController.runIfStoppedForStartToken(stopToken) {
                context.stopService(Intent(context, MeowVpnService::class.java))
                context.stopService(Intent(context, MeowProxyService::class.java))
                context.stopService(Intent(context, MeowProbeService::class.java))
                MeowApplication.clearServiceState()
                MeowApplication.clearRuntimeIntent()
                MeowQuickSettingsTileService.requestRefresh(context)
            }
        }, 1_200L)
    }

    private fun startRuntime(context: Context, targetMode: String) {
        val runningMode = SingboxController.serviceMode
        if (SingboxController.running && runningMode != targetMode) {
            context.startService(
                Intent(context, serviceClass(runningMode)).setAction(MeowBoxService.ACTION_STOP),
            )
            SingboxController.awaitStopped { stopped ->
                if (stopped) {
                    MeowQuickSettingsTileService.enqueueStart(context, targetMode)
                } else {
                    SingboxController.log(
                        "error",
                        "widget mode switch aborted: $runningMode stop timed out",
                    )
                    MeowQuickSettingsTileService.requestRefresh(context)
                }
            }
            return
        }
        MeowQuickSettingsTileService.enqueueStart(context, targetMode)
    }

    private fun serviceClass(mode: String): Class<out android.app.Service> =
        when (mode) {
            RuntimeServiceModeResolver.PROXY -> MeowProxyService::class.java
            RuntimeServiceModeResolver.PROBE -> MeowProbeService::class.java
            else -> MeowVpnService::class.java
        }

    private fun openApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?: Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        context.startActivity(intent)
    }
}

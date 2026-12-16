/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Foreground VpnService extending WireGuard's GoBackend.VpnService with Disconnect notification action.
 */
package io.braveo.vpn.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import com.fullscreen.tube.MainActivity
import com.fullscreen.tube.R
import com.wireguard.android.backend.GoBackend
import io.braveo.vpn.WireGuardTunnelManager
import java.lang.ref.WeakReference

class BraveOVpnService : GoBackend.VpnService() {

    override fun onCreate() {
        super.onCreate()
        activeServiceRef = WeakReference(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            WireGuardTunnelManager.getInstance(applicationContext).disconnectAsync()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val regionLabel = intent?.getStringExtra(EXTRA_REGION_LABEL) ?: "BraveO Shield VPN"
        val notification = buildNotification(regionLabel, throughputText = "Encrypted WireGuard tunnel")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
        }
        runCatching { WireGuardTunnelManager.getInstance(applicationContext).onServiceDestroyed() }
        super.onDestroy()
    }

    fun updateNotification(regionLabel: String, throughputText: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(regionLabel, throughputText))
    }

    private fun buildNotification(regionLabel: String, throughputText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, BraveOVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.braveo_logo)
            .setContentTitle("BraveO Shield VPN • $regionLabel")
            .setContentText(throughputText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Disconnect", disconnectIntent)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "BraveO Shield VPN",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Status and quick disconnect for BraveO WireGuard VPN"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_DISCONNECT = "io.braveo.vpn.ACTION_DISCONNECT"
        const val EXTRA_REGION_LABEL = "region_label"
        private const val CHANNEL_ID = "braveo_shield_vpn"
        private const val NOTIFICATION_ID = 7101

        @Volatile
        internal var activeServiceRef: WeakReference<BraveOVpnService>? = null

        fun protectSocket(socket: java.net.Socket): Boolean =
            activeServiceRef?.get()?.protect(socket) ?: true
    }
}

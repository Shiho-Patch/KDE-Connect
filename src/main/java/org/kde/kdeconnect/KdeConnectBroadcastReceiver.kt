/*
 * SPDX-FileCopyrightText: 2014 Albert Vaca Cintora <albertvaka@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
*/
package org.kde.kdeconnect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.util.Log

class KdeConnectBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {

        val action = intent.action

        when (action) {

            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_BOOT_COMPLETED -> {

                if (BackgroundService.isUserPaused(context)) {
                    Log.i("KdeConnect", "Auto start BLOCKED (user paused)")
                    return
                }

                Log.i("KdeConnect", "Auto start allowed")
                BackgroundService.Start(context)
            }


            WifiManager.SUPPLICANT_CONNECTION_CHANGE_ACTION,
            WifiManager.WIFI_STATE_CHANGED_ACTION,
            ConnectivityManager.CONNECTIVITY_ACTION,
            Intent.ACTION_SCREEN_ON -> {

                val paused = BackgroundService.isUserPaused(context)
                val running = BackgroundService.instance != null

                if (paused) {
                    Log.i("KdeConnect", "Refresh BLOCKED (paused=$paused, running=$running)")
                    return
                }

                Log.i("KdeConnect", "Refreshing connections")
                BackgroundService.ForceRefreshConnections(context)
            }


            else -> Log.i("BroadcastReceiver", "Ignoring broadcast event: ${intent.action}")
        }

    }
}

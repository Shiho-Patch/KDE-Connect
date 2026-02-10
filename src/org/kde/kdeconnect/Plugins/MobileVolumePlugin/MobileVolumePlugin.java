/*
 * MobileVolumePlugin.java - This file is part of KDE Connect's Android App
 * implementation of Mobile Volume Plugin on the Android side. Provides ability to handle and apply volume stream changes sent from desktop via KDE
 *
 * SPDX-FileCopyrightText: 2025 Dhanajayan Krishnamoorthi  <dhanajayan99@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */

package org.kde.kdeconnect.Plugins.MobileVolumePlugin;

import android.database.ContentObserver;
import android.media.AudioManager;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.kde.kdeconnect.Helpers.VolumeHelperKt;
import org.kde.kdeconnect.NetworkPacket;
import org.kde.kdeconnect.Plugins.Plugin;
import org.kde.kdeconnect.Plugins.PluginFactory;
import org.kde.kdeconnect_tp.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@PluginFactory.LoadablePlugin
public class MobileVolumePlugin extends Plugin {
    private final static String PACKET_TYPE_MOBILEVOLUME = "kdeconnect.mobilevolume";
    private static final String PACKET_TYPE_MOBILEVOLUME_REQUEST = "kdeconnect.mobilevolume.request";
    private static final String PACKET_TYPE_MOBILEVOLUME_RESPONSE = "kdeconnect.mobilevolume.response";
    private static final String PACKET_TYPE_MOBILEVOLUME_TYPE_CHANGE = "kdeconnect.mobilevolume.change";
    private static final String PACKET_TYPE_MOBILEVOLUME_TYPE_TYPE_STREAMS = "kdeconnect.mobilevolume.streams";

    private AudioManager audioManager;
    private VolumeObserver volumeObserver;

    private static final String LOG_TAG = "KDE/MobileVolume";
    boolean linked = false;

    @Override
    public @NonNull String getDisplayName() {
        return context.getString(R.string.pref_plugin_mobilevolume);
    }

    @Override
    public @NonNull String getDescription() {
        return context.getString(R.string.pref_plugin_mobilevolume);
    }

    @Override
    public @NonNull String[] getSupportedPacketTypes() {
        return new String[]{
                PACKET_TYPE_MOBILEVOLUME,
                PACKET_TYPE_MOBILEVOLUME_REQUEST,
                PACKET_TYPE_MOBILEVOLUME_RESPONSE,
                PACKET_TYPE_MOBILEVOLUME_TYPE_CHANGE,
                PACKET_TYPE_MOBILEVOLUME_TYPE_TYPE_STREAMS
        };
    }

    @Override
    public @NonNull String[] getOutgoingPacketTypes() {
        return new String[]{
                PACKET_TYPE_MOBILEVOLUME,
                PACKET_TYPE_MOBILEVOLUME_REQUEST,
                PACKET_TYPE_MOBILEVOLUME_RESPONSE,
                PACKET_TYPE_MOBILEVOLUME_TYPE_CHANGE,
                PACKET_TYPE_MOBILEVOLUME_TYPE_TYPE_STREAMS
        };
    }

    @Override
    public boolean isEnabledByDefault() {
        return true;
    }

    @Override
    public boolean onCreate() {
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        linked = isNotificationLinkedToRingtone(context);

        Handler mainHandler = new Handler(Looper.getMainLooper());
        volumeObserver = new VolumeObserver(mainHandler);

        context.getContentResolver().registerContentObserver(
                Settings.System.CONTENT_URI, true, volumeObserver);

        Log.i(LOG_TAG, "MobileVolume plugin initialized");
        return true;
    }

    @Override
    public void onDestroy() {
        context.getContentResolver().unregisterContentObserver(volumeObserver);
        super.onDestroy();
    }

    public static boolean isNotificationLinkedToRingtone(Context context) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        int notif = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
        int ring = am.getStreamVolume(AudioManager.STREAM_RING);

        if (notif < am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)) {
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, notif + 1, 0);
            int newRing = am.getStreamVolume(AudioManager.STREAM_RING);
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, notif, 0);
            return newRing != ring;
        }

        if (notif > 0) {
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, notif - 1, 0);
            int newRing = am.getStreamVolume(AudioManager.STREAM_RING);
            am.setStreamVolume(AudioManager.STREAM_NOTIFICATION, notif, 0);
            return newRing != ring;
        }

        return false;
    }

    private static String getStreamName(int streamType) {
        switch (streamType) {
            case AudioManager.STREAM_VOICE_CALL:
                return "Voice Call";
            case AudioManager.STREAM_SYSTEM:
                return "System";
            case AudioManager.STREAM_RING:
                return "Ringtone";
            case AudioManager.STREAM_MUSIC:
                return "Media";
            case AudioManager.STREAM_ALARM:
                return "Alarm";
            case AudioManager.STREAM_NOTIFICATION:
                return "Notification";
            default:
                return "Unknown (" + streamType + ")";
        }
    }

    /**
     * Observes volume changes locally and triggers sync.
     */
    private class VolumeObserver extends ContentObserver {
        VolumeObserver(Handler handler) {
            super(handler);
        }

        @Override
        public void onChange(boolean selfChange) {
            // Send detailed stream information when volume changes
            sendAvailableStreams();
        }
    }

    @DrawableRes
    @Override
    public int getIcon() {
        return R.drawable.ic_volume;
    }

    @Override
    public boolean onPacketReceived(@NonNull NetworkPacket np) {
        Log.i(LOG_TAG, "Received packet: " + np.getType());

        switch (np.getType()) {
            case PACKET_TYPE_MOBILEVOLUME_REQUEST:
                // Send both streams info and current status when requested
                sendAvailableStreams();
                sendVolumeStatus();
                return true;

            case PACKET_TYPE_MOBILEVOLUME_TYPE_CHANGE:
                return handleVolumeChange(np);

            default:
                Log.w(LOG_TAG, "Unknown packet type: " + np.getType());
                return false;
        }
    }

    /**
     * Sends current stream volumes to the connected device.
     */
    private void sendVolumeStatus() {
        JSONObject volumes = new JSONObject();
        try {
            for (int stream : getAllStreams()) {
                String name = getStreamName(stream);
                int vol = audioManager.getStreamVolume(stream);
                volumes.put(name, vol);
            }

            NetworkPacket packet = new NetworkPacket(PACKET_TYPE_MOBILEVOLUME_RESPONSE);
            packet.set("volumes", volumes.toString());
            packet.set("notification_linked", linked);

            getDevice().sendPacket(packet);

//            Log.i(LOG_TAG, "Sent volume status: " + volumes.toString());

        } catch (JSONException e) {
            Log.e(LOG_TAG, "Error creating volume status JSON", e);
        }
    }

    /**
     * Sends the list of available streams (name, current, max) as JSON array.
     */
    private void sendAvailableStreams() {
        JSONArray streamsArray = new JSONArray();
        try {
            for (int stream : getAllStreams()) {
                JSONObject streamInfo = new JSONObject();
                streamInfo.put("stream", stream);
                streamInfo.put("name", getStreamName(stream));
                streamInfo.put("current", audioManager.getStreamVolume(stream));
                streamInfo.put("max", audioManager.getStreamMaxVolume(stream));
                streamsArray.put(streamInfo);
            }

            NetworkPacket np = new NetworkPacket(PACKET_TYPE_MOBILEVOLUME_TYPE_TYPE_STREAMS);
            np.set("streams", streamsArray.toString());
            getDevice().sendPacket(np);

//            Log.i(LOG_TAG, "Sent available streams: " + streamsArray.toString());

        } catch (JSONException e) {
            Log.e(LOG_TAG, "Error creating streams JSON", e);
        }
    }

    /**
     * Applies volume change from a received packet.
     */
    private boolean handleVolumeChange(NetworkPacket np) {
        try {
            Log.i(LOG_TAG, "Handling volume change: " + np.toString());

            if (np.has("stream") && np.has("volume")) {
                int stream = np.getInt("stream");
                int vol = np.getInt("volume");

                // Validate volume range
                int maxVol = audioManager.getStreamMaxVolume(stream);
                if (vol < 0) vol = 0;
                if (vol > maxVol) vol = maxVol;

                audioManager.setStreamVolume(stream, vol, 0);
                Log.i(LOG_TAG, "Set stream " + stream + " to volume " + vol);
                return true;

            } else if (np.has("stream") && np.has("stepPercent")) {
                int stream = np.getInt("stream");
                int step = np.getInt("stepPercent");

                int current = audioManager.getStreamVolume(stream);
                int max = audioManager.getStreamMaxVolume(stream);
                int newVol = VolumeHelperKt.calculateNewVolume(current, max, step);

                audioManager.setStreamVolume(stream, newVol, 0);
                Log.i(LOG_TAG, "Set stream " + stream + " to volume " + newVol + " (step: " + step + "%)");
                return true;
            }

        } catch (Exception e) {
            Log.e(LOG_TAG, "Error handling volume change", e);
        }
        return false;
    }

    /**
     * Returns all relevant streams.
     */
    private int[] getAllStreams() {
        List<Integer> streams = new ArrayList<>(Arrays.asList(
                AudioManager.STREAM_VOICE_CALL,
                AudioManager.STREAM_SYSTEM,
                AudioManager.STREAM_RING,
                AudioManager.STREAM_MUSIC,
                AudioManager.STREAM_ALARM,
                AudioManager.STREAM_NOTIFICATION
        ));

        // Convert to int[]
        int[] result = new int[streams.size()];
        for (int i = 0; i < streams.size(); i++) {
            result[i] = streams.get(i);
        }
        return result;
    }
}
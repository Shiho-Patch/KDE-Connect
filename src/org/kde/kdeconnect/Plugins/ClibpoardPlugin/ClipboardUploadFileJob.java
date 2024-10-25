package org.kde.kdeconnect.Plugins.ClibpoardPlugin;

import androidx.annotation.NonNull;

import org.kde.kdeconnect.Device;
import org.kde.kdeconnect.NetworkPacket;
import org.kde.kdeconnect.Plugins.SharePlugin.CompositeReceiveFileJob;
import org.kde.kdeconnect.Plugins.SharePlugin.CompositeUploadFileJob;
import org.kde.kdeconnect.async.BackgroundJob;

/**
 * A type of {@link BackgroundJob} that sends a single file meant to be set to clipboard to another device.
 * In practise is a modified version of {@link CompositeUploadFileJob} made for only sending a single file,
 * since there is no sense in sending multiple files to the clipboard.
 *
 * <p>
 *     An upload request is a {@link NetworkPacket}.
 * </p>
 * <p>
 *     Packet should have a 'filename' property and a payload. If the payload is
 *     missing, we'll just send an empty file.
 * </p>
 * <p>
 *     The I/O-part of this file sending is handled by
 *     {@link Device#sendPacketBlocking(NetworkPacket, Device.SendPacketStatusCallback)}.
 * </p>
 *
 * @see CompositeReceiveFileJob
 */
public class ClipboardUploadFileJob extends BackgroundJob<Device, Void> {
    private final NetworkPacket currentNetworkPacket;
    private final Device.SendPacketStatusCallback sendPacketStatusCallback;
    private Boolean isRunning;

    public ClipboardUploadFileJob(@NonNull Device device, NetworkPacket np, @NonNull Callback<Void> callback) {
        super(device, callback);

        currentNetworkPacket = np;
        sendPacketStatusCallback = new SendPacketStatusCallback();
        isRunning = false;
    }

    private Device getDevice() { return getRequestInfo(); }

    @Override
    public void run() {
        try {
            isRunning = true;

            while (!isCancelled()) {
                // We set sendPayloadFromSameThread to true so this call blocks until the payload
                // has been received by the other end,  so payloads are sent one by one.
                if (!getDevice().sendPacketBlocking(currentNetworkPacket, sendPacketStatusCallback, true)) {
                    throw new RuntimeException("Sending packet failed");
                }
            }

            reportResult(null);
        } catch (RuntimeException e) {
            reportError(e);
        } finally {
            currentNetworkPacket.getPayload().close();
            isRunning = false;
        }
    }

    public boolean isRunning() {
        return isRunning;
    }

    private class SendPacketStatusCallback extends Device.SendPacketStatusCallback {
        @Override
        public void onPayloadProgressChanged(int percent) {}

        @Override
        public void onSuccess() {}

        @Override
        public void onFailure(Throwable e) {}
    }
}


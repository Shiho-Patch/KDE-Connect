package org.kde.kdeconnect.Plugins.ClibpoardPlugin;

import android.net.Uri;
import android.os.Environment;
import android.util.Log;
import android.util.Pair;

import androidx.core.content.FileProvider;
import androidx.documentfile.provider.DocumentFile;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.kde.kdeconnect.Device;
import org.kde.kdeconnect.Helpers.FilesHelper;
import org.kde.kdeconnect.NetworkPacket;
import org.kde.kdeconnect.Plugins.SharePlugin.CompositeReceiveFileJob;
import org.kde.kdeconnect.Plugins.SharePlugin.CompositeUploadFileJob;
import org.kde.kdeconnect.Plugins.SharePlugin.ShareSettingsFragment;
import org.kde.kdeconnect.async.BackgroundJob;
import org.kde.kdeconnect_tp.R;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/**
 * A type of {@link BackgroundJob} that reads clipboard file from another device.
 * In practise is a modified version of {@link CompositeReceiveFileJob}
 * made for only receiving a single file, since there is no sense in sending multiple files to the clipboard.
 * <p>
 *     We receive the request as a {@link NetworkPacket}s.
 * </p>
 * <p>
 *     The packet should have a 'filename' property and a payload. If the payload is missing,
 *     we'll just create an empty file.
 * </p>
 * <p>
 *     The I/O-part of this file reading is handled by {@link #receiveFile(InputStream, OutputStream)}.
 * </p>
 *
 * @see CompositeUploadFileJob
 */
public class ClipboardReceiveFileJob extends BackgroundJob<Device, Uri> {
    private final NetworkPacket currentNetworkPacket;
    private Boolean isRunning;

    public ClipboardReceiveFileJob(Device device, NetworkPacket np, Callback<Uri> callBack) {
        super(device, callBack);

        currentNetworkPacket = np;
        isRunning = false;
    }

    private Device getDevice() {
        return getRequestInfo();
    }

    @Override
    public void run() {
        isRunning = true;
        OutputStream outputStream = null;

        try {
            DocumentFile fileDocument = null;
            File rawFile = null;

            while (!isCancelled()) {
                String currentFileName = currentNetworkPacket.getString("filename", Long.toString(System.currentTimeMillis()));

                Pair<File, DocumentFile> result = getDocumentFileFor(currentFileName);
                rawFile = result.first;
                fileDocument = result.second;

                if (currentNetworkPacket.hasPayload()) {
                    outputStream = new BufferedOutputStream(getDevice().getContext().getContentResolver().openOutputStream(fileDocument.getUri()));
                    InputStream inputStream = Objects.requireNonNull(currentNetworkPacket.getPayload()).getInputStream();

                    long received = receiveFile(inputStream, outputStream);

                    currentNetworkPacket.getPayload().close();

                    if (received != currentNetworkPacket.getPayloadSize()) {
                        fileDocument.delete();

                        if (!isCancelled()) {
                            throw new RuntimeException("Failed to receive: " + currentFileName + " received:" + received + " bytes, expected: " + currentNetworkPacket.getPayloadSize() + " bytes");
                        }
                    } else {
                        break;
                    }
                }
            }

            if (isCancelled()) {
                return;
            }

            Uri contentUri = FileProvider.getUriForFile(getDevice().getContext(), "org.kde.kdeconnect_tp.debug.fileprovider", rawFile);

            reportResult(contentUri);
        } catch (Exception e) {

            Log.e("Clipboardplugin", "Error receiving file", e);

            reportError(e);
        } finally {
            currentNetworkPacket.getPayload().close();

            try {
                IOUtils.close(outputStream);
            } catch (IOException ignored) {}

            isRunning = false;
        }
    }

    public boolean isRunning() {
        return isRunning;
    }

    private long receiveFile(InputStream input, OutputStream output) throws IOException {
        byte[] data = new byte[4096];
        int count;
        long received = 0;

        while ((count = input.read(data)) >= 0 && !isCancelled()) {
            received += count;

            output.write(data, 0, count);
        }

        output.flush();

        return received;
    }

    private Pair<File, DocumentFile> getDocumentFileFor(final String filename) {
        File pictureDir = getDevice().getContext().getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (pictureDir == null) {
            throw new RuntimeException("Could not access Pictures directory");
        }

        String filenameToUse = FilesHelper.findNonExistingNameForNewFile(pictureDir.getAbsolutePath(), filename);
        File targetFile = new File(pictureDir, filenameToUse);

        DocumentFile folderDocument = DocumentFile.fromFile(pictureDir);
        String displayName = FilenameUtils.getBaseName(filenameToUse);
        String mimeType = FilesHelper.getMimeTypeFromFile(filenameToUse);
        if ("*/*".equals(mimeType)) {
            displayName = filenameToUse;
        }

        DocumentFile fileDocument = folderDocument.createFile(mimeType, displayName);
        if (fileDocument == null) {
            throw new RuntimeException("Failed to create file: " + filenameToUse);
        }

        return new Pair<>(targetFile, fileDocument);
    }
}

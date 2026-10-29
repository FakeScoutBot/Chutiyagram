package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

import java.io.File;

/**
 * Tries to download the media of a message that was just deleted by someone else and kept locally.
 * The server keeps serving the file for a short time after the deletion, then it is gone for good.
 * Always on, best effort: if the file cannot be loaded nothing happens.
 */
public class ScoutDeletedMediaDownloader {

    private static final long LIMIT_WIFI = 55L * 1024 * 1024;
    private static final long LIMIT_CELLULAR = 15L * 1024 * 1024;

    /** Safe to call from any thread. */
    public static void download(int account, TLRPC.Message message) {
        if (message == null || message.media == null || message.media.ttl_seconds != 0) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            try {
                start(account, message);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    private static void start(int account, TLRPC.Message message) {
        if (!ApplicationLoader.isNetworkOnline()) {
            return;
        }
        long limit = ApplicationLoader.isConnectedToWiFi() ? LIMIT_WIFI : LIMIT_CELLULAR;
        TLRPC.Document document = MessageObject.getDocument(message);
        TLRPC.Photo photo = document == null ? MessageObject.getPhoto(message) : null;
        if (document == null && photo == null) {
            return;
        }
        MessageObject parent = new MessageObject(account, message, false, false);
        FileLoader loader = FileLoader.getInstance(account);
        if (document != null) {
            if (document instanceof TLRPC.TL_documentEmpty || document.size > limit) {
                FileLog.d("KeepDeleted: media skipped, size " + document.size);
                return;
            }
            File path = loader.getPathToAttach(document);
            if (path != null && path.exists()) {
                return;
            }
            FileLog.d("KeepDeleted: auto download document " + message.id + " size=" + document.size);
            loader.loadFile(document, parent, FileLoader.PRIORITY_NORMAL, 0);
        } else {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
            if (size == null || size instanceof TLRPC.TL_photoSizeEmpty || size.size > limit) {
                return;
            }
            File path = loader.getPathToAttach(size);
            if (path != null && path.exists()) {
                return;
            }
            FileLog.d("KeepDeleted: auto download photo " + message.id + " size=" + size.size);
            loader.loadFile(ImageLocation.getForPhoto(size, photo), parent, null, FileLoader.PRIORITY_NORMAL, 0);
        }
    }
}

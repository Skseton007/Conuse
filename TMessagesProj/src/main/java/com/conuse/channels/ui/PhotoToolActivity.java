/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels.ui;

import android.app.Dialog;
import android.content.Intent;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ImageUpdater;

/** Base for tool screens that pick and upload one photo (uploaded once, reused for every chat/bot). */
abstract class PhotoToolActivity extends BaseFragment implements ImageUpdater.ImageUpdaterDelegate {

    protected ImageUpdater imageUpdater;
    protected TLRPC.InputFile photo;
    protected boolean uploading;

    @Override
    public boolean onFragmentCreate() {
        imageUpdater = new ImageUpdater(false, ImageUpdater.FOR_TYPE_CHANNEL, false);
        imageUpdater.parentFragment = this;
        imageUpdater.setDelegate(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        if (imageUpdater != null) {
            imageUpdater.clear();
        }
        super.onFragmentDestroy();
    }

    protected void pickPhoto() {
        imageUpdater.openMenu(false, null, null, 0);
    }

    /** Called on the UI thread when the photo state changed. */
    protected abstract void onPhotoChanged();

    @Override
    public void didStartUpload(boolean fromAvatarConstructor, boolean isVideo) {
        AndroidUtilities.runOnUIThread(() -> {
            uploading = true;
            onPhotoChanged();
        });
    }

    @Override
    public void didUploadFailed() {
        AndroidUtilities.runOnUIThread(() -> {
            uploading = false;
            onPhotoChanged();
        });
    }

    @Override
    public void didUploadPhoto(TLRPC.InputFile file, TLRPC.InputFile video, double videoStartTimestamp, String videoPath,
                               TLRPC.PhotoSize bigSize, TLRPC.PhotoSize smallSize, boolean isVideo, TLRPC.VideoSize emojiMarkup) {
        AndroidUtilities.runOnUIThread(() -> {
            uploading = false;
            if (file != null) {
                photo = file;
            }
            onPhotoChanged();
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        imageUpdater.onResume();
    }

    @Override
    public void onPause() {
        super.onPause();
        imageUpdater.onPause();
    }

    @Override
    public boolean dismissDialogOnPause(Dialog dialog) {
        return imageUpdater.dismissDialogOnPause(dialog) && super.dismissDialogOnPause(dialog);
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        imageUpdater.onRequestPermissionsResultFragment(requestCode, permissions, grantResults);
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        imageUpdater.onActivityResult(requestCode, resultCode, data);
    }
}

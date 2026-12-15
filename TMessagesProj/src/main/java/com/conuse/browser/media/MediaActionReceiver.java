/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.media;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Buttons of the media and focus-time notifications (not exported). */
public class MediaActionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (a == null) {
            return;
        }
        MediaCenter c = MediaCenter.get();
        switch (a) {
            case MediaPlayService.PLAY:
                c.play();
                break;
            case MediaPlayService.PAUSE:
                c.pause();
                break;
            case MediaPlayService.BACK:
                c.seekBy(-10);
                break;
            case MediaPlayService.FORWARD:
                c.seekBy(10);
                break;
            case MediaPlayService.NEXT:
                c.next();
                break;
            case MediaPlayService.STOP:
                c.stop();
                break;
            case MediaPlayService.EXTEND_5:
                c.extendFocus(5);
                break;
            case MediaPlayService.EXTEND_15:
                c.extendFocus(15);
                break;
            case MediaPlayService.CLOSE:
                c.closeForToday();
                break;
        }
    }
}

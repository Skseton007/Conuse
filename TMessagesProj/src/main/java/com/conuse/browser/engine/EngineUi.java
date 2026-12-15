/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.browser.engine;

import android.app.Activity;
import android.net.Uri;

/**
 * What an engine needs from the screen that shows it: the Activity (dialogs), Android runtime
 * permissions and the system file picker. The browser Activity implements it and hands itself to
 * tabs through {@link BrowserEngine#attachContext}.
 */
public interface EngineUi {

    Activity activity();

    /** Asks for Android permissions (camera, microphone, location); result = all granted. */
    void requestPermissions(String[] permissions, BrowserEngine.Result<Boolean> granted);

    /** Opens the system file picker (or camera when capture is set); result = picked files or null. */
    void pickFiles(String[] mimeTypes, boolean multiple, boolean capture, BrowserEngine.Result<Uri[]> picked);
}

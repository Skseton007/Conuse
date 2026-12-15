/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import org.telegram.messenger.AndroidUtilities;

import java.util.concurrent.CopyOnWriteArrayList;

/** Tells open CRM screens that data changed (coalesced, UI thread). */
public final class CrmUi {

    public interface Listener {
        void onCrmChanged();
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static boolean posted;

    private static final Runnable fire = () -> {
        posted = false;
        for (Listener l : listeners) {
            try {
                l.onCrmChanged();
            } catch (Throwable ignore) {
            }
        }
    };

    private CrmUi() {
    }

    public static void add(Listener l) {
        listeners.addIfAbsent(l);
    }

    public static void remove(Listener l) {
        listeners.remove(l);
    }

    /** Any thread. Screens refresh at most every 700 ms. */
    public static void changed() {
        AndroidUtilities.runOnUIThread(() -> {
            if (!posted && !listeners.isEmpty()) {
                posted = true;
                AndroidUtilities.runOnUIThread(fire, 700);
            }
        });
    }
}

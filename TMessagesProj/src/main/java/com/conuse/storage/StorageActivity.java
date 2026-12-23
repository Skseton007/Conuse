/*
 * Conuse - unofficial Telegram client. GPL v2 or later.
 */
package com.conuse.storage;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.conuse.accounts.AccountOrder;
import com.conuse.browser.ui.BrowserStorage;
import com.conuse.ui.Ui;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

/**
 * Settings → Storage, the one place for it (owner's rule, 2026-12-23): the cache goes by itself every
 * night; downloaded photos, videos and files go only by hand, for one ID or for all, and the browser's data too.
 */
public class StorageActivity extends BaseFragment {

    private LinearLayout content;
    private DownloadedMedia media;
    private long cache = -1;
    private boolean working;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, "Storage");
        View[] root = new View[1];
        content = Ui.scroll(context, root);
        fragmentView = root[0];
        build(context);
        load();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Utilities.globalQueue.postRunnable(() -> {
            DownloadedMedia m = DownloadedMedia.read();
            long c = DailyCacheClean.cacheBytes();
            AndroidUtilities.runOnUIThread(() -> {
                media = m;
                cache = c;
                if (getParentActivity() != null) {
                    build(getParentActivity());
                }
            });
        });
    }

    private static String size(long bytes) {
        return bytes < 0 ? "…" : AndroidUtilities.formatFileSize(bytes);
    }

    private void build(Context context) {
        content.removeAllViews();

        LinearLayout auto = Ui.card(context, content);
        auto.addView(Ui.header(context, "Cache: cleared by itself"));
        long last = DailyCacheClean.lastClean();
        auto.addView(Ui.check(context, "Clear cache every night at 12:00",
                last == 0 ? "Not run yet" : "Last: " + LocaleController.formatDateTime(last / 1000, true) + " · " + size(DailyCacheClean.lastFreedBytes()) + " freed",
                DailyCacheClean.isOn(), true, DailyCacheClean::setOn));
        auto.addView(Ui.rowValue(context, "Clear cache now", size(cache), R.drawable.msg_clearcache, false, () -> DailyCacheClean.run(freed -> {
            if (getParentActivity() != null) {
                Toast.makeText(getParentActivity(), freed < 0 ? "A download or upload is running. The cache is cleared when it ends."
                        : "Cache cleared: " + size(freed) + " freed", Toast.LENGTH_SHORT).show();
            }
            load();
        })));
        content.addView(Ui.info(context, "Only the cache Android shows in App info, for all IDs and the browser. Downloaded photos, videos and files, chats, "
                + "logins and settings stay. Profile photos and stickers load again when you see them."));

        LinearLayout card = Ui.card(context, content);
        card.addView(Ui.header(context, "Downloaded photos, videos and files"));
        card.addView(Ui.rowValue(context, "All IDs together", size(media == null ? -1 : media.total), R.drawable.msg_delete, true,
                () -> ask(null, "all IDs", media == null ? 0 : media.total)));
        java.util.List<Integer> slots = AccountOrder.sortedAccounts();
        for (int i = 0; i < slots.size(); i++) {
            int slot = slots.get(i);
            TLRPC.User u = UserConfig.getInstance(slot).getCurrentUser();
            String name = u == null ? "ID " + (slot + 1) : UserObject.getUserName(u);
            long b = media == null ? -1 : media.bytes.containsKey(slot) ? media.bytes.get(slot) : 0;
            card.addView(Ui.rowValue(context, name, size(b), R.drawable.msg_contacts, true, () -> ask(slot, name, b)));
        }
        long rest = media == null || !media.bytes.containsKey(DownloadedMedia.UNKNOWN) ? 0 : media.bytes.get(DownloadedMedia.UNKNOWN);
        if (rest > 0) {
            card.addView(Ui.rowValue(context, "Older files, ID not known", size(rest), R.drawable.msg_view_file, false,
                    () -> ask(DownloadedMedia.UNKNOWN, "older files", rest)));
        }
        content.addView(Ui.info(context, "Deleted only when you tap here. Everything stays in Telegram's cloud and loads again when you open it. "
                + "What you saved to the gallery or to Downloads is not touched."));

        LinearLayout browser = Ui.card(context, content);
        browser.addView(Ui.header(context, "Browser"));
        browser.addView(Ui.row(context, "Clear browsing data", R.drawable.msg_clear, true, () -> BrowserStorage.clearData(getParentActivity())));
        browser.addView(Ui.row(context, "Browser downloads", R.drawable.msg_download, false, () -> {
            Activity a = getParentActivity();
            if (a != null) {
                a.startActivity(new Intent(a, com.conuse.browser.ui.DownloadsActivity.class));
            }
        }));
        content.addView(Ui.info(context, "Browsing data: cookies (you are signed out of websites), history, site data. You choose what goes."));
    }

    private void ask(Integer slot, String name, long bytes) {
        Context c = getParentActivity();
        if (c == null || media == null || working) {
            return;
        }
        if (bytes <= 0) {
            Toast.makeText(c, "Nothing to delete", Toast.LENGTH_SHORT).show();
            return;
        }
        if (DailyCacheClean.transfersRunning()) {
            Toast.makeText(c, "A download or upload is running. Try again when it ends.", Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setTitle("Delete " + size(bytes) + "?");
        b.setMessage("Downloaded photos, videos, files and voice messages of " + name + " are removed from this phone. They stay in Telegram and load again when you open them.");
        b.setPositiveButton("Delete", (d, w) -> {
            working = true;
            DownloadedMedia m = media;
            Utilities.globalQueue.postRunnable(() -> {
                long freed = m.delete(slot);
                AndroidUtilities.runOnUIThread(() -> {
                    working = false;
                    if (getParentActivity() != null) {
                        Toast.makeText(getParentActivity(), size(freed) + " freed", Toast.LENGTH_SHORT).show();
                    }
                    load();
                });
            });
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }
}

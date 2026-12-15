/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.backup;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;

import com.conuse.ui.Ui;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Backup and restore: one file with Conuse's settings; no login sessions, no API keys. */
public class BackupActivity extends BaseFragment {

    private static final int EXPORT = 7311;
    private static final int IMPORT = 7312;

    @Override
    public View createView(Context context) {
        Ui.setupActionBar(this, actionBar, context.getString(R.string.conuse_bak_title));
        View[] root = new View[1];
        LinearLayout content = Ui.scroll(context, root);
        fragmentView = root[0];
        content.addView(Ui.info(context, context.getString(R.string.conuse_bak_info)));
        content.addView(Ui.info(context, context.getString(R.string.conuse_bak_info_hinglish)));
        LinearLayout card = Ui.card(context, content);
        card.addView(Ui.header(context, context.getString(R.string.conuse_bak_title)));
        card.addView(Ui.row(context, context.getString(R.string.conuse_bak_export), R.drawable.msg_download, true, this::export));
        card.addView(Ui.row(context, context.getString(R.string.conuse_bak_import), R.drawable.msg_retry, false, this::pickRestore));
        content.addView(Ui.info(context, context.getString(R.string.conuse_bak_excluded)));
        return fragmentView;
    }

    private void export() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        i.putExtra(Intent.EXTRA_TITLE, "Conuse-backup-" + stamp + ".json");
        start(i, EXPORT);
    }

    private void pickRestore() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        start(i, IMPORT);
    }

    private void start(Intent i, int code) {
        try {
            getParentActivity().startActivityForResult(i, code);
        } catch (Exception e) {
            alert(getParentActivity().getString(R.string.conuse_bak_title), e.getMessage());
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        if (requestCode == EXPORT) {
            AlertDialog spinner = new AlertDialog(c, AlertDialog.ALERT_TYPE_SPINNER);
            spinner.setCanCancel(false);
            showDialog(spinner);
            Utilities.globalQueue.postRunnable(() -> {
                BackupManager.Summary summary = null;
                Exception error = null;
                try {
                    summary = BackupManager.export(uri);
                } catch (Exception e) {
                    error = e;
                }
                final BackupManager.Summary s = summary;
                final Exception err = error;
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        spinner.dismiss();
                    } catch (Exception ignore) {
                    }
                    Context cur = getParentActivity();
                    if (cur == null) {
                        return;
                    }
                    if (err != null) {
                        alert(cur.getString(R.string.conuse_bak_failed), err.getMessage());
                    } else {
                        alert(cur.getString(R.string.conuse_bak_done), cur.getString(R.string.conuse_bak_export_done, s.settingsFiles, s.templates, s.templateFiles, s.schedules, s.providers.length())
                                + "\n" + browserLine(s)
                                + (s.skippedFiles > 0 ? "\n\n" + cur.getString(R.string.conuse_bak_files_skipped, s.skippedFiles) : ""));
                    }
                });
            });
        } else if (requestCode == IMPORT) {
            AlertDialog spinner = new AlertDialog(c, AlertDialog.ALERT_TYPE_SPINNER);
            spinner.setCanCancel(false);
            showDialog(spinner);
            Utilities.globalQueue.postRunnable(() -> {
                JSONObject loaded = null;
                BackupManager.Summary summary = null;
                Exception error = null;
                try {
                    loaded = BackupManager.read(uri);
                    summary = BackupManager.describe(loaded);
                } catch (Exception e) {
                    error = e;
                }
                final JSONObject root = loaded;
                final BackupManager.Summary s = summary;
                final Exception err = error;
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        spinner.dismiss();
                    } catch (Exception ignore) {
                    }
                    Context cur = getParentActivity();
                    if (cur == null) {
                        return;
                    }
                    if (err != null) {
                        alert(cur.getString(R.string.conuse_bak_failed), err.getMessage());
                        return;
                    }
                    AlertDialog.Builder b = new AlertDialog.Builder(cur);
                    b.setTitle(cur.getString(R.string.conuse_bak_import));
                    b.setMessage(cur.getString(R.string.conuse_bak_restore_preview, s.created, s.settingsFiles, s.templates, s.schedules, names(s.providers)) + "\n\n" + browserLine(s));
                    b.setPositiveButton(cur.getString(R.string.conuse_bak_restore_go), (d, w) -> doRestore(root, s));
                    b.setNegativeButton(org.telegram.messenger.LocaleController.getString(R.string.Cancel), null);
                    showDialog(b.create());
                });
            });
        }
    }

    private void doRestore(JSONObject root, BackupManager.Summary s) {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog spinner = new AlertDialog(c, AlertDialog.ALERT_TYPE_SPINNER);
        spinner.setCanCancel(false);
        showDialog(spinner);
        Utilities.globalQueue.postRunnable(() -> {
            Exception error = null;
            try {
                BackupManager.restore(root);
            } catch (Exception e) {
                error = e;
            }
            final Exception err = error;
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    spinner.dismiss();
                } catch (Exception ignore) {
                }
                Context cur = getParentActivity();
                if (cur == null) {
                    return;
                }
                if (err != null) {
                    alert(cur.getString(R.string.conuse_bak_failed), err.getMessage());
                    return;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(cur);
                b.setTitle(cur.getString(R.string.conuse_bak_done));
                b.setMessage(cur.getString(R.string.conuse_bak_restored, names(s.providers)));
                b.setPositiveButton(cur.getString(R.string.conuse_bak_restart), (d, w) -> restart(cur));
                b.setNegativeButton(cur.getString(R.string.conuse_bak_later), null);
                showDialog(b.create());
            });
        });
    }

    private static String browserLine(BackupManager.Summary s) {
        com.conuse.browser.data.BrowserBackup.Counts b = s.browser;
        return "Browser: " + b.bookmarks + " bookmarks, " + b.favourites + " favourites, " + b.sites + " site settings, "
                + b.extensions + " extensions (names only; reinstall them from Extensions). Passwords and history are never in backups."
                + "\nCRM: " + s.crm.people + " people, " + s.crm.tags + " tags, " + s.crm.purchases + " purchases (with notes, fields and reminder history).";
    }

    private static String names(JSONArray providers) {
        if (providers == null || providers.length() == 0) {
            return "—";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < providers.length(); i++) {
            JSONObject p = providers.optJSONObject(i);
            if (p == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String type = p.optString("type");
            String label = p.optString("label");
            sb.append(label.isEmpty() ? type : label + " (" + type + ")");
        }
        return sb.toString();
    }

    private static void restart(Context c) {
        Intent i = new Intent(c, LaunchActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        c.startActivity(i);
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private void alert(String title, String text) {
        Context c = getParentActivity();
        if (c == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setTitle(title);
        b.setMessage(text == null ? "" : text);
        b.setPositiveButton(org.telegram.messenger.LocaleController.getString(R.string.OK), null);
        showDialog(b.create());
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.channels;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.tgnet.tl.TL_bots;

import java.util.ArrayList;
import java.util.List;

/**
 * Changes the name, bio, description and/or picture of bots this account owns. Uses Telegram's
 * owner API (bots.setBotInfo and photos.uploadProfilePhoto with the bot field) — the same thing
 * @BotFather does, so no BotFather chat and no bot token are needed.
 */
public final class BotJob extends ChannelJob {

    public static final String KIND = "bots";
    private static final int INFO = 0;
    private static final int PHOTO = 1;

    public interface BotsLoaded {
        void run(List<TLRPC.User> bots, String error);
    }

    private final long[] botIds;
    private final String name;
    private final String about;
    private final String description;
    private final TLRPC.InputFile photoFile;
    private final boolean wantsPhoto;
    private final List<long[]> steps = new ArrayList<>();
    private final int resumeIndex;
    private int index;

    public BotJob(int account, long[] botIds, String name, String about, String description, TLRPC.InputFile photoFile, boolean wantsPhoto) {
        this(account, botIds, name, about, description, photoFile, wantsPhoto, 0);
    }

    private BotJob(int account, long[] botIds, String name, String about, String description, TLRPC.InputFile photoFile, boolean wantsPhoto, int resumeIndex) {
        super(account);
        this.botIds = botIds;
        this.name = name == null ? "" : name.trim();
        this.about = about;
        this.description = description;
        this.photoFile = photoFile;
        this.wantsPhoto = wantsPhoto;
        this.resumeIndex = Math.max(0, resumeIndex);
    }

    /** The bots this account created (owner API). */
    public static void loadBots(int account, BotsLoaded done) {
        Tg.read(account, new TL_bots.getAdminedBots(), (response, error) -> {
            if (error != null) {
                done.run(new ArrayList<>(), com.conuse.channels.core.Pacer.explain(error.text));
                return;
            }
            List<TLRPC.User> bots = new ArrayList<>();
            if (response instanceof Vector) {
                for (Object o : ((Vector<?>) response).objects) {
                    if (o instanceof TLRPC.User) {
                        bots.add((TLRPC.User) o);
                    }
                }
            }
            MessagesController.getInstance(account).putUsers(new ArrayList<>(bots), false);
            done.run(bots, null);
        });
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public String title() {
        return "Bots · " + botIds.length + (botIds.length == 1 ? " bot" : " bots");
    }

    @Override
    public long baseGapMs() {
        return 2500;
    }

    private boolean hasInfo() {
        return !name.isEmpty() || about != null || description != null;
    }

    @Override
    public void prepare(Tg.Progress progress, PrepareDone done) {
        steps.clear();
        index = 0;
        MessagesController mc = MessagesController.getInstance(account);
        StringBuilder list = new StringBuilder();
        for (long id : botIds) {
            TLRPC.User u = mc.getUser(id);
            if (u == null) {
                continue;
            }
            list.append("\n• ").append(UserObject.getUserName(u));
            if (u.username != null) {
                list.append(" (@").append(u.username).append(')');
            }
            if (hasInfo()) {
                steps.add(new long[]{id, INFO});
            }
            if (wantsPhoto) {
                steps.add(new long[]{id, PHOTO});
            }
        }
        total = steps.size();
        index = Math.min(resumeIndex, steps.size());
        this.done = index;
        if (!hasNext()) {
            done.run(null, "Pick at least one bot and one thing to change.");
            return;
        }
        StringBuilder sb = new StringBuilder("Bots that will change:").append(list);
        if (index > 0) {
            sb.append("\nResuming from step ").append(index + 1).append(" of ").append(total).append('.');
        }
        if (!name.isEmpty()) {
            sb.append("\n\nNew name: ").append(name);
        }
        if (about != null) {
            sb.append("\nNew bio: ").append(about.isEmpty() ? "(empty)" : about);
        }
        if (description != null) {
            sb.append("\nNew description: ").append(description.isEmpty() ? "(empty)" : BulkEditJob.clip(description));
        }
        if (wantsPhoto) {
            sb.append("\nNew picture: yes").append(photoFile == null ? " (pick it again — it was lost when the app closed)" : "");
        }
        done.run(sb.toString(), null);
    }

    @Override
    public boolean hasNext() {
        return index < steps.size();
    }

    @Override
    public void step(StepOut out) {
        long[] s = steps.get(index);
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.User bot = mc.getUser(s[0]);
        if (bot == null) {
            out.same("Bot not found");
            return;
        }
        if (s[1] == INFO) {
            TL_bots.setBotInfo req = new TL_bots.setBotInfo();
            req.bot = mc.getInputUser(bot);
            req.flags |= 4;
            req.lang_code = "";
            if (!name.isEmpty()) {
                req.name = name;
                req.flags |= 8;
            }
            if (about != null) {
                req.about = about;
                req.flags |= 1;
            }
            if (description != null) {
                req.description = description;
                req.flags |= 2;
            }
            Tg.send(account, req, (response, error) -> {
                if (error == null) {
                    out.ok();
                } else {
                    out.error(error);
                }
            });
        } else {
            if (photoFile == null) {
                out.same("Picture needs to be picked again");
                return;
            }
            TLRPC.TL_photos_uploadProfilePhoto req = new TLRPC.TL_photos_uploadProfilePhoto();
            req.file = photoFile;
            req.flags |= 1;
            req.bot = mc.getInputUser(bot);
            req.flags |= 32;
            Tg.send(account, req, (response, error) -> {
                if (error == null) {
                    out.ok();
                } else {
                    out.error(error);
                }
            });
        }
    }

    @Override
    public int advance(boolean fatal) {
        long bot = steps.get(index)[0];
        index++;
        if (!fatal) {
            return 0;
        }
        int skipped = 0;
        while (index < steps.size() && steps.get(index)[0] == bot) {
            index++;
            skipped++;
        }
        return skipped;
    }

    @Override
    protected void writeSpec(JSONObject o) throws JSONException {
        o.put("bots", array(botIds));
        o.put("name", name);
        if (about != null) {
            o.put("about", about);
        }
        if (description != null) {
            o.put("description", description);
        }
        o.put("photo", wantsPhoto);
        o.put("index", index);
    }

    static BotJob read(int account, JSONObject o) {
        return new BotJob(account, longs(o.optJSONArray("bots")), o.optString("name"),
                o.has("about") ? o.optString("about") : null,
                o.has("description") ? o.optString("description") : null, null, o.optBoolean("photo"), o.optInt("index"));
    }
}

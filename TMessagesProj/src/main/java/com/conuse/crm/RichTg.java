/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm;

import android.graphics.Paint;

import com.conuse.crm.core.RichText;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.ChatActivityEnterView;

import java.util.ArrayList;
import java.util.List;

/** Telegram side of {@link RichText}: message entities, the chat editor's spans, formatted sends. */
public final class RichTg {

    private RichTg() {
    }

    public static ArrayList<TLRPC.MessageEntity> toTl(List<RichText.Ent> ents) {
        ArrayList<TLRPC.MessageEntity> out = new ArrayList<>();
        if (ents == null) {
            return out;
        }
        for (RichText.Ent e : ents) {
            TLRPC.MessageEntity t;
            switch (e.type) {
                case RichText.BOLD: t = new TLRPC.TL_messageEntityBold(); break;
                case RichText.ITALIC: t = new TLRPC.TL_messageEntityItalic(); break;
                case RichText.UNDERLINE: t = new TLRPC.TL_messageEntityUnderline(); break;
                case RichText.STRIKE: t = new TLRPC.TL_messageEntityStrike(); break;
                case RichText.SPOILER: t = new TLRPC.TL_messageEntitySpoiler(); break;
                case RichText.CODE: t = new TLRPC.TL_messageEntityCode(); break;
                case RichText.PRE:
                    t = new TLRPC.TL_messageEntityPre();
                    t.language = e.lang == null ? "" : e.lang;
                    break;
                case RichText.QUOTE:
                    t = new TLRPC.TL_messageEntityBlockquote();
                    t.collapsed = e.collapsed;
                    break;
                case RichText.LINK:
                    t = new TLRPC.TL_messageEntityTextUrl();
                    t.url = e.url;
                    break;
                case RichText.EMOJI:
                    TLRPC.TL_messageEntityCustomEmoji ce = new TLRPC.TL_messageEntityCustomEmoji();
                    ce.document_id = e.docId;
                    t = ce;
                    break;
                default:
                    continue;
            }
            t.offset = e.offset;
            t.length = e.length;
            out.add(t);
        }
        return out;
    }

    public static List<RichText.Ent> fromTl(List<TLRPC.MessageEntity> ents) {
        List<RichText.Ent> out = new ArrayList<>();
        if (ents == null) {
            return out;
        }
        for (TLRPC.MessageEntity t : ents) {
            RichText.Ent e = new RichText.Ent();
            if (t instanceof TLRPC.TL_messageEntityBold) {
                e.type = RichText.BOLD;
            } else if (t instanceof TLRPC.TL_messageEntityItalic) {
                e.type = RichText.ITALIC;
            } else if (t instanceof TLRPC.TL_messageEntityUnderline) {
                e.type = RichText.UNDERLINE;
            } else if (t instanceof TLRPC.TL_messageEntityStrike) {
                e.type = RichText.STRIKE;
            } else if (t instanceof TLRPC.TL_messageEntitySpoiler) {
                e.type = RichText.SPOILER;
            } else if (t instanceof TLRPC.TL_messageEntityCode) {
                e.type = RichText.CODE;
            } else if (t instanceof TLRPC.TL_messageEntityPre) {
                e.type = RichText.PRE;
                e.lang = t.language;
            } else if (t instanceof TLRPC.TL_messageEntityBlockquote) {
                e.type = RichText.QUOTE;
                e.collapsed = t.collapsed;
            } else if (t instanceof TLRPC.TL_messageEntityTextUrl) {
                e.type = RichText.LINK;
                e.url = t.url;
            } else if (t instanceof TLRPC.TL_messageEntityCustomEmoji) {
                e.type = RichText.EMOJI;
                e.docId = ((TLRPC.TL_messageEntityCustomEmoji) t).document_id;
            } else {
                continue; // plain links, @mentions, #tags: Telegram finds those itself
            }
            e.offset = t.offset;
            e.length = t.length;
            out.add(e);
        }
        return out;
    }

    /** What the owner typed in a formatting editor (spans, or **bold** / `mono` typed by hand) → markup. */
    public static String fromEditor(int account, CharSequence typed) {
        CharSequence[] m = {AndroidUtilities.getTrimmedString(typed == null ? "" : typed)};
        ArrayList<TLRPC.MessageEntity> ents = MediaDataController.getInstance(account).getEntities(m, true);
        return RichText.toMarkup(m[0].toString(), fromTl(ents));
    }

    /** Markup → text with spans for the editor. */
    public static CharSequence toEditor(String markup, Paint.FontMetricsInt fm) {
        RichText.Doc d = RichText.parse(markup);
        try {
            CharSequence cs = ChatActivityEnterView.applyMessageEntities(toTl(d.ents), d.text, fm);
            return cs != null ? cs : d.text;
        } catch (Throwable t) {
            return d.text;
        }
    }

    /** UI thread. Sends a filled-in formatted message through Telegram's normal path. */
    public static void send(int account, long peer, RichText.Doc d) {
        SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(d.text, peer);
        ArrayList<TLRPC.MessageEntity> ents = toTl(d.ents);
        if (!ents.isEmpty()) {
            p.entities = ents;
        }
        SendMessagesHelper.getInstance(account).sendMessage(p);
    }
}

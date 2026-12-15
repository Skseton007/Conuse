"""Builds the two "CRM style" themes from Telegram's own Day / Night theme files.

    python conuse-tools/make_crm_themes.py

Writes TMessagesProj/src/main/assets/conuse_crm.attheme (light) and conuse_crm_night.attheme
(dark): Telegram's file with the CRM (iOS-like) palette on top. Keys Telegram does not know are
ignored by the app, so the lists can stay generous.

Inside a chat (every "chat_" key) the look stays Telegram's own (user, 2026-12-15): the light
theme leaves all chat keys out, so the app uses Telegram's built-in chat colours and its default
green pattern wallpaper; the dark theme keeps the Night file's chat colours.
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "TMessagesProj", "src", "main", "assets")

# iOS system colours (light / dark)
L = dict(bg=0xFFF2F2F7, card=0xFFFFFFFF, text=0xFF000000, text2=0xFF8E8E93, text3=0xFF6D6D72, sep=0xFFC6C6C8,
         blue=0xFF007AFF, blue_dim=0xFF0062CC, green=0xFF34C759, red=0xFFFF3B30, orange=0xFFFF9500,
         in_bubble=0xFFE9E9EB, wall=0xFFFFFFFF, out_time=0xFFD6E8FF, field=0xFFE5E5EA)
D = dict(bg=0xFF000000, card=0xFF1C1C1E, text=0xFFFFFFFF, text2=0xFF8E8E93, text3=0xFF98989F, sep=0xFF38383A,
         blue=0xFF0A84FF, blue_dim=0xFF0060DF, green=0xFF30D158, red=0xFFFF453A, orange=0xFFFF9F0A,
         in_bubble=0xFF262629, wall=0xFF000000, out_time=0xFFCFE4FF, field=0xFF2C2C2E)


def palette(c):
    return {
        # grouped screens: grey page, white cards
        "windowBackgroundGray": c["bg"], "windowBackgroundWhite": c["card"], "windowBackgroundGrayShadow": c["bg"],
        "windowBackgroundWhiteBlackText": c["text"], "windowBackgroundWhiteGrayText": c["text2"],
        "windowBackgroundWhiteGrayText2": c["text2"], "windowBackgroundWhiteGrayText3": c["text2"],
        "windowBackgroundWhiteGrayText4": c["text2"], "windowBackgroundWhiteGrayText6": c["text2"],
        "windowBackgroundWhiteGrayText7": c["text2"], "windowBackgroundWhiteGrayText8": c["text2"],
        "windowBackgroundWhiteHintText": c["text2"], "windowBackgroundWhiteGrayIcon": c["text2"],
        "windowBackgroundWhiteBlueHeader": c["text3"], "windowBackgroundWhiteBlueText": c["blue"],
        "windowBackgroundWhiteBlueText2": c["blue"], "windowBackgroundWhiteBlueText3": c["blue"],
        "windowBackgroundWhiteBlueText4": c["blue"], "windowBackgroundWhiteBlueText5": c["blue"],
        "windowBackgroundWhiteBlueText6": c["blue"], "windowBackgroundWhiteBlueText7": c["blue"],
        "windowBackgroundWhiteBlueButton": c["blue"], "windowBackgroundWhiteBlueIcon": c["blue"],
        "windowBackgroundWhiteLinkText": c["blue"], "windowBackgroundWhiteValueText": c["text2"],
        "windowBackgroundWhiteRedText": c["red"], "windowBackgroundWhiteRedText2": c["red"],
        "windowBackgroundWhiteRedText5": c["red"], "windowBackgroundWhiteGreenText": c["green"],
        "windowBackgroundWhiteGreenText2": c["green"], "windowBackgroundWhiteInputField": c["sep"],
        "windowBackgroundWhiteInputFieldActivated": c["blue"], "divider": c["sep"],
        "windowBackgroundChecked": c["green"], "windowBackgroundUnchecked": c["text2"],
        # top bar: like the page, blue icons, black title
        "actionBarDefault": c["card"], "actionBarDefaultIcon": c["blue"], "actionBarDefaultTitle": c["text"],
        "actionBarDefaultSubtitle": c["text2"], "actionBarDefaultSelector": 0x1F000000 if c is L else 0x1FFFFFFF,
        "actionBarActionModeDefault": c["card"], "actionBarActionModeDefaultIcon": c["blue"],
        "actionBarDefaultSearch": c["text"], "actionBarDefaultSearchPlaceholder": c["text2"],
        "actionBarTabActiveText": c["blue"], "actionBarTabLine": c["blue"], "actionBarTabUnactiveText": c["text2"],
        "actionBarDefaultSubmenuBackground": c["card"], "actionBarDefaultSubmenuItem": c["text"],
        "actionBarDefaultSubmenuItemIcon": c["text2"],
        # switches, checks, buttons: iOS green / blue
        "switchTrack": c["field"], "switchTrackChecked": c["blue"], "switchThumb": 0xFFFFFFFF,
        "switchThumbChecked": 0xFFFFFFFF, "switch2Track": c["field"], "switch2TrackChecked": c["green"],
        "checkbox": c["blue"], "checkboxCheck": 0xFFFFFFFF, "checkboxSquareBackground": c["blue"],
        "radioBackgroundChecked": c["blue"], "featuredStickers_addButton": c["blue"],
        "featuredStickers_addButtonPressed": c["blue_dim"], "featuredStickers_buttonText": 0xFFFFFFFF,
        "dialogButton": c["blue"], "dialogTextBlue": c["blue"], "dialogTextBlue2": c["blue"],
        "dialogTextBlue4": c["blue"], "dialogLineProgress": c["blue"], "dialogBackground": c["card"],
        "dialogBackgroundGray": c["bg"], "dialogTextBlack": c["text"], "dialogTextGray": c["text2"],
        "dialogTextGray2": c["text2"], "dialogTextGray3": c["text2"], "dialogCheckboxSquareBackground": c["blue"],
        "dialogRadioBackgroundChecked": c["blue"], "dialogRoundCheckBox": c["blue"],
        "dialogTextRed": c["red"], "text_RedBold": c["red"], "text_RedRegular": c["red"],
        # chat list
        "chats_name": c["text"], "chats_message": c["text2"], "chats_date": c["text2"], "chats_draft": c["red"],
        "chats_unreadCounter": c["blue"], "chats_unreadCounterText": 0xFFFFFFFF, "chats_onlineCircle": c["green"],
        "chats_verifiedBackground": c["blue"], "chats_actionBackground": c["blue"], "chats_actionPressedBackground": c["blue_dim"],
        "chats_actionIcon": 0xFFFFFFFF, "chats_menuBackground": c["card"], "chats_menuItemText": c["text"],
        "chats_menuItemIcon": c["text2"], "chats_secretName": c["green"], "chats_sentCheck": c["blue"],
        "chats_sentClock": c["text2"], "chats_attachMessage": c["blue"], "chats_nameMessage": c["text"],
        "chats_pinnedOverlay": 0x08000000 if c is L else 0x0FFFFFFF, "chats_tabletSelectedOverlay": 0x0F000000,
        "chats_unreadCounterMuted": c["text2"],
        # chats: iMessage-like bubbles, plain page
        "chat_wallpaper": c["wall"], "chat_outBubble": c["blue"], "chat_outBubbleSelected": c["blue_dim"],
        "chat_messageTextOut": 0xFFFFFFFF, "chat_outTimeText": c["out_time"], "chat_outSentCheck": c["out_time"],
        "chat_outSentCheckSelected": c["out_time"], "chat_outSentCheckRead": c["out_time"],
        "chat_outSentCheckReadSelected": c["out_time"], "chat_outSentClock": c["out_time"],
        "chat_outViews": c["out_time"], "chat_outReplyLine": 0xFFFFFFFF, "chat_outReplyNameText": 0xFFFFFFFF,
        "chat_outReplyMessageText": 0xFFFFFFFF, "chat_outLinkText": 0xFFFFFFFF, "chat_outForwardedNameText": 0xFFFFFFFF,
        "chat_outFileNameText": 0xFFFFFFFF, "chat_outFileInfoText": c["out_time"], "chat_outAudioTitleText": 0xFFFFFFFF,
        "chat_outLoader": 0xFFFFFFFF, "chat_outLoaderSelected": 0xFFFFFFFF, "chat_outMediaIcon": c["blue"],
        "chat_outMediaIconSelected": c["blue_dim"], "chat_outPreviewLine": 0xFFFFFFFF, "chat_outSiteNameText": 0xFFFFFFFF,
        "chat_outContactNameText": 0xFFFFFFFF, "chat_outInstant": 0xFFFFFFFF, "chat_outInstantSelected": 0xFFFFFFFF,
        "chat_outTextSelectionHighlight": 0x66FFFFFF, "chat_outTextSelectionCursor": 0xFFFFFFFF,
        "chat_outBubbleShadow": 0x00000000, "chat_inBubbleShadow": 0x00000000,
        "chat_inBubble": c["in_bubble"], "chat_inBubbleSelected": c["sep"], "chat_messageTextIn": c["text"],
        "chat_inTimeText": c["text2"], "chat_inViews": c["text2"], "chat_messageLinkIn": c["blue"],
        "chat_inReplyLine": c["blue"], "chat_inReplyNameText": c["blue"], "chat_inForwardedNameText": c["blue"],
        "chat_inLoader": c["blue"], "chat_inMediaIcon": 0xFFFFFFFF, "chat_inPreviewLine": c["blue"],
        "chat_inSiteNameText": c["blue"], "chat_inInstant": c["blue"],
        "chat_messagePanelBackground": c["card"], "chat_messagePanelText": c["text"], "chat_messagePanelHint": c["text2"],
        "chat_messagePanelIcons": c["text2"], "chat_messagePanelSend": c["blue"], "chat_messagePanelVoiceBackground": c["blue"],
        "chat_fieldOverlayText": c["blue"], "chat_goDownButtonCounterBackground": c["blue"],
        "chat_serviceBackground": 0x99787880 if c is L else 0x99303034, "chat_serviceText": 0xFFFFFFFF,
        "chat_emojiPanelBackground": c["bg"], "chat_emojiPanelIconSelected": c["blue"],
        "chat_recordedVoiceBackground": c["blue"], "chat_recordVoiceCancel": c["blue"],
        "chat_topPanelLine": c["blue"], "chat_topPanelTitle": c["blue"], "chat_topPanelBackground": c["card"],
        "chat_status": c["text2"], "chat_unreadMessagesStartBackground": c["bg"], "chat_unreadMessagesStartText": c["text2"],
        "chat_unreadMessagesStartArrowIcon": c["text2"], "chat_replyPanelLine": c["sep"], "chat_replyPanelName": c["blue"],
        "chat_attachActiveTab": c["blue"], "chat_TextSelectionCursor": c["blue"],
        "chat_inBubbleSelectedOverlay": 0x00000000,
        "profile_actionBackground": c["blue"], "profile_actionIcon": 0xFFFFFFFF, "profile_tabSelectedText": c["blue"],
        "profile_tabSelectedLine": c["blue"], "profile_verifiedBackground": c["blue"], "profile_status": c["text2"],
        "avatar_backgroundActionBarBlue": c["card"], "avatar_actionBarIconBlue": c["blue"],
        "avatar_subtitleInProfileBlue": c["text2"], "avatar_actionBarSelectorBlue": 0x1F000000,
        "listSelectorSDK21": 0x14000000 if c is L else 0x14FFFFFF, "listSelector": 0x14000000 if c is L else 0x14FFFFFF,
        "fastScrollActive": c["blue"], "player_progress": c["blue"], "inappPlayerPlayPause": c["blue"],
        "returnToCallBackground": c["blue"], "undo_background": 0xF2333333 if c is L else 0xF22C2C2E,
        "contextProgressInner1": c["sep"], "contextProgressOuter1": c["blue"],
        "progressCircle": c["blue"], "key_graySectionText": c["text3"], "graySectionText": c["text3"],
        "graySection": c["bg"], "groupcreate_spanBackground": c["field"],
    }

# keys that would bring gradients/wallpapers back (outside the chat screen)
DROP_PREFIX = ("chat_outBubbleGradient", "chat_wallpaper_gradient", "chat_inBubbleGradient")
# the chat screen: Telegram's own look (see the top)
CHAT = "chat_"


def signed(v):
    v &= 0xFFFFFFFF
    return v - (1 << 32) if v >= 1 << 31 else v


def build(src, dst, colors, base_chat):
    """base_chat: keep the source file's chat keys (True) or leave them all out (False = Telegram defaults)."""
    with open(os.path.join(ASSETS, src), encoding="utf-8") as f:
        lines = f.read().splitlines()
    pal = {k: v for k, v in palette(colors).items() if not k.startswith(CHAT)}
    out, seen = [], set()
    for line in lines:
        if "=" not in line or line.startswith("WPS") or line.startswith("WLS"):
            if line.startswith("WPS") or line.startswith("WLS"):
                break  # embedded wallpaper: not wanted
            out.append(line)
            continue
        key = line.split("=", 1)[0]
        if key.startswith(CHAT):
            if base_chat:
                out.append(line)
            continue
        if key.startswith(DROP_PREFIX):
            continue
        if key in pal:
            out.append("%s=%d" % (key, signed(pal[key])))
            seen.add(key)
        else:
            out.append(line)
    for key, val in pal.items():
        if key not in seen:
            out.append("%s=%d" % (key, signed(val)))
    with open(os.path.join(ASSETS, dst), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    print(dst, len(out), "keys")


if __name__ == "__main__":
    build("day.attheme", "conuse_crm.attheme", L, False)
    build("night.attheme", "conuse_crm_night.attheme", D, True)

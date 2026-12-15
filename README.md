<div align="center">

<img src="https://capsule-render.vercel.app/api?type=waving&color=0:3b1f8f,50:6a4bd8,100:2f8fe0&height=190&section=header&text=Conuse&fontSize=72&fontColor=ffffff&fontAlignY=36&desc=Telegram%20%2B%20AI%20auto-reply%20%2B%20browser%20%2B%20CRM%2C%20in%20one%20app&descAlignY=58&descSize=18" alt="Conuse" width="100%"/>

**[हिन्दी में पढ़ें (Read in Hindi)](README.hi.md)**

<img src="docs/media/logo.png" alt="Conuse logo" width="110"/>

### ⬇️ Download (free)

<a href="https://github.com/Skseton007/Conuse/releases/latest"><img src="https://img.shields.io/badge/Download-High--End-2f8fe0?style=for-the-badge&logo=android&logoColor=white" alt="Download High-End"/></a>
<a href="https://github.com/Skseton007/Conuse/releases/latest"><img src="https://img.shields.io/badge/Download-Low--End-6a4bd8?style=for-the-badge&logo=android&logoColor=white" alt="Download Low-End"/></a>
<a href="https://github.com/Skseton007/Conuse/releases/latest"><img src="https://img.shields.io/badge/Download-Universal-34c759?style=for-the-badge&logo=android&logoColor=white" alt="Download Universal"/></a>

| Button | Who it is for |
|:--|:--|
| **High-End** (`Conuse-HighEnd-…apk`) | **Most phones from 2019 on** with 4 GB RAM or more (64-bit: Samsung A/M/S, Redmi, Realme, vivo, OPPO, OnePlus, Pixel…). **Pick this if unsure.** |
| **Low-End** (`Conuse-LowEnd-…apk`) | **Old or budget phones** with 1–3 GB RAM or a 32-bit Android. Smaller file. |
| **Universal** (`Conuse-Universal-…apk`) | **Any phone**, also tablets and Chromebooks. Biggest file. |

<sub>All three are on the <a href="https://github.com/Skseton007/Conuse/releases/latest">latest release page</a> with their SHA-256 checksums. Android 6 or newer.</sub>

<img src="docs/screenshots/conuse-overview.png" alt="Conuse screens: chat list with Share and Course Store, Settings, Update, Browser, AI auto-reply, faster downloads" width="100%"/>

<a href="https://git.io/typing-svg"><img src="https://readme-typing-svg.demolab.com?font=Fira+Code&weight=600&size=20&pause=1200&color=6A4BD8&center=true&vCenter=true&width=600&lines=AI+replies+to+your+customers+%F0%9F%A4%96;A+real+browser+inside+Telegram+%F0%9F%8C%90;Up+to+1000+accounts+%F0%9F%91%A5;Updates+itself+from+GitHub+%E2%AC%86%EF%B8%8F" alt="Typing animation"/></a>

<a href="https://github.com/Skseton007/Conuse/releases/latest"><img src="https://img.shields.io/github/v/release/Skseton007/Conuse?label=version&color=6a4bd8" alt="Version"/></a>
<img src="https://img.shields.io/badge/Android-6.0%2B-34c759?logo=android&logoColor=white" alt="Android 6+"/>
<a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL-blue" alt="License GPL"/></a>
<a href="https://github.com/Skseton007/Conuse/releases"><img src="https://img.shields.io/github/downloads/Skseton007/Conuse/total?color=2f8fe0" alt="Downloads"/></a>
<a href="https://github.com/Skseton007/Conuse/stargazers"><img src="https://img.shields.io/github/stars/Skseton007/Conuse?style=social" alt="Stars"/></a>

</div>

---

## 📑 Table of contents

1. [What is Conuse?](#-what-is-conuse)
2. [Conuse vs normal Telegram](#-conuse-vs-normal-telegram)
3. [Main features](#-main-features)
4. [How the app is built](#-how-the-app-is-built)
5. [Which version should I download?](#-which-version-should-i-download)
6. [Install, step by step](#-install-step-by-step)
7. [How to use each feature](#-how-to-use-each-feature)
8. [How updates work](#-how-updates-work)
9. [Build from source](#-build-from-source)
10. [FAQ and troubleshooting](#-faq-and-troubleshooting)
11. [Changelog](#-changelog)
12. [Credits and license](#-credits-and-license)

---

## 💡 What is Conuse?

Conuse is a free Telegram app for Android. It has everything normal Telegram has, **plus** an AI that can
answer your customers, a real web browser, tools for channel owners, a simple CRM and up to 1000 accounts.

It is an **unofficial** app built from Telegram's open-source Android code. It talks only to Telegram's
own servers; Conuse has **no server of its own**. Your chats stay on Telegram, your login stays on your phone.

## 🆚 Conuse vs normal Telegram

| | Normal Telegram | Conuse |
|:--|:--:|:--:|
| Chats, groups, channels, calls, stickers | ✅ | ✅ |
| Accounts at the same time | 3 (4 with Premium) | **up to 1000** |
| Default account + drag to reorder accounts | ❌ | ✅ |
| AI auto-reply to customers (many AI providers) | ❌ | ✅ |
| Built-in browser with ad blocking and extensions | ❌ | ✅ |
| YouTube without Shorts / feed / ads (your choice) | ❌ | ✅ |
| Bulk edit channel posts, copy posts, manage bots | ❌ | ✅ |
| CRM: leads, reminders, welcome message | ❌ | ✅ |
| Scheduled and repeating messages, quick replies | partly | ✅ |
| Choose 2–12 parallel connections per download | ❌ | ✅ |
| Unlimited pinned chats (extra pins on your phone) | ❌ | ✅ |
| Hide stories | ❌ | ✅ |
| Fingerprint app lock | passcode only | ✅ |
| One-file backup of all app settings | ❌ | ✅ |
| Updates itself from GitHub, with Rollback | ❌ | ✅ |

## ✨ Main features

<details open>
<summary><b>🤖 AI auto-reply</b></summary>

- Answers private messages for you, in the customer's language, using **your own instructions**.
- Works with many AI providers: Claude, Gemini, OpenAI, Grok, Groq, OpenRouter, DeepSeek, Mistral, Together,
  Fireworks, Perplexity, Cerebras, SambaNova, NVIDIA NIM, Hugging Face, Cohere, Qwen, Kimi, GLM, or any
  OpenAI-compatible server.
- Add **many keys**: if one key fails or hits its limit, Conuse **instantly** tries the next one.
- Keys are stored encrypted on your phone (Android Keystore) and are never in backups.
- Asks each person once whether an AI may answer them (nothing reaches an AI before they say yes).
- "Needs you" list for chats the AI should not handle (abuse, payment questions, voice messages…).
- Train it by talking: a hands-free voice mode in many languages.
- *Example:* a customer writes "price of the course?" at 2 AM → Conuse answers with your price list and
  shares your demo post.
</details>

<details>
<summary><b>🌐 Built-in browser</b></summary>

- A real browser engine (Firefox GeckoView), tabs, incognito, profiles, bookmarks, history, saved passwords.
- **uBlock Origin** built in, plus other Firefox extensions; tracking protection shield.
- Address bar at the bottom (or top, your choice), reader mode, PDF viewer, QR scanner, find in page.
- **YouTube section**: hide Shorts, home feed, comments or related videos (Unhook-style switches), block
  YouTube ads, audio-only mode, popup player, background play, sleep timer.
- **Downloads** with parallel parts and resume, page videos and pictures, streams, YouTube videos/audio.
- Battery: background tabs go quiet, idle tabs can sleep.
- *Example:* tap **Browser** at the top, watch a lecture in the popup player and keep chatting.
</details>

<details>
<summary><b>📢 Channel Tools</b></summary>

- Bulk edit posts (find and replace, add a footer) in channels you own or admin.
- Same name, photo and description for many channels at once.
- Copy posts to another channel **without** "Forwarded from".
- Change your bots' name, bio and picture.
- Always shows a preview first and a report at the end; works slowly on purpose to respect Telegram's limits.
</details>

<details>
<summary><b>📇 CRM</b></summary>

- Today's card: who to follow up, new leads, replies waiting.
- People list with tags, custom fields, purchases and lead score; export to CSV.
- Gentle reminders after 2 / 7 / 15 days (only during your chosen hours, with daily limits).
- Welcome and "busy" messages with Telegram formatting.
</details>

<details>
<summary><b>👥 Accounts, chats and look</b></summary>

- Up to **1000 accounts**; drag to reorder; a ⭐ default account that opens every time.
- **Unlimited pins**: pins past Telegram's limit are kept on your phone.
- **Hide stories** switch.
- Two app styles (clean CRM style or classic), dark mode, accent colours, app icons.
- **Fingerprint app lock** (your passcode always works too).
</details>

<details>
<summary><b>⚡ Speed, battery and storage</b></summary>

- **Parallel connections** (2–12) for downloads and uploads. Measured on a free account, same 50 MB file:
  2 connections ≈ 2–5 MB/s, 12 connections ≈ 10–12 MB/s. (Telegram Premium is still faster; Conuse does not
  fake Premium.)
- Download manager: speed, time left, pause, resume, cancel.
- Battery-friendly background connection so messages arrive without Google push.
- Clears the cache automatically once a day (on by default, can be switched off).
</details>

<details>
<summary><b>🗓️ Scheduler, quick replies, backup</b></summary>

- Scheduled messages (once, daily, weekly), sent by Telegram's servers even when your phone is off.
- Quick replies: saved messages with a photo or file, sent in one tap from any chat (⋮ → Quick replies).
- **Backup**: one file with all Conuse settings. Never includes logins, AI keys or passwords.
</details>

<details>
<summary><b>🧭 New in 1.0.0: switcher, Share, Course Store, Update</b></summary>

- **Telegram | Browser** switcher: two clear buttons, at the top or bottom (Settings → Conuse).
- **Share** button: send Conuse to a friend.
- **Course Store** button: opens our course store.
- **Update** page: new versions, What's New, one-tap update, Rollback.

<img src="docs/media/demo.gif" alt="Demo: switcher position, Settings, Update page, browser" width="300"/>
</details>

## 🧱 How the app is built

```mermaid
flowchart LR
    U([You]) --> T[Telegram screens<br/>chats, settings]
    U --> B[Browser<br/>Firefox GeckoView]
    T --> C[Conuse features<br/>AI, CRM, Channel Tools,<br/>scheduler, backup, updates]
    C --> T
    T <-->|MTProto| TG[(Telegram servers)]
    C -->|your own keys| AI[(AI providers)]
    C -->|public API| GH[(GitHub Releases<br/>updates)]
    B --> WEB[(Websites)]
```

| Folder | In plain words |
|:--|:--|
| `TMessagesProj/src/main/java/org/telegram/` | Telegram's own app (with small marked `// Conuse:` hooks) |
| `TMessagesProj/src/main/java/com/conuse/` | **All Conuse features**, one folder each: `ai`, `browser`, `channels`, `crm`, `schedule`, `backup`, `update`, `accounts`, … |
| `TMessagesProj/jni/` | Telegram's native (C/C++) code: network, video, calls |
| `TMessagesProj_App/` | The Android app module that builds the APKs |
| `conuse-tools/` | Build helper, secret scanner, icon scripts |
| `docs/` | Screenshots and the demo GIF |

**Tech stack:** Java 17, Android SDK 36 (min Android 6), Gradle, NDK + CMake, Telegram's MTProto (tgnet),
Firefox GeckoView, AndroidX Media3, NewPipe Extractor (YouTube downloads), Android Keystore (encrypted keys).

## 🤔 Which version should I download?

| Your phone | Download |
|:--|:--|
| Bought in 2019 or later, 4 GB RAM or more | **High-End** |
| Not sure | **High-End** (Conuse's Update page later picks the right one by itself) |
| Old or cheap phone, 1–3 GB RAM | **Low-End** |
| Android tells you "App not installed" with High-End | **Low-End**, and if that fails too, **Universal** |
| Tablet, Chromebook, emulator | **Universal** |

> Tip: Settings → About phone shows your RAM. Very new phones are 64-bit only and cannot run Low-End.

## 📲 Install, step by step

1. Open the [latest release](https://github.com/Skseton007/Conuse/releases/latest) on your phone.
2. Tap the APK for your phone (see the table above) and download it.
3. Open the downloaded file. Android asks to **allow "Install unknown apps"** for your browser or file manager: tap
   **Settings → Allow from this source**, then go back.
4. Tap **Install**.
5. Open Conuse and log in with your phone number, like normal Telegram (the code comes in your other Telegram app or by SMS).
6. Done! Conuse can sit next to the official Telegram app; they don't disturb each other.

## 🧑‍🏫 How to use each feature

<details>
<summary><b>Turn on AI auto-reply</b></summary>

1. Settings → **Conuse** → **Auto-reply and AI** → **AI providers and keys** → add a provider and your key.
2. **AI instructions (training)**: write (or say) what you sell, prices, how to talk.
3. Switch **Auto-reply** on. Test from another account first.
</details>

<details>
<summary><b>Use the browser</b></summary>

1. Tap **Browser** at the top (or bottom). Type an address or a search.
2. Long-press the app icon for **New tab**, **Incognito**, **Scan QR**, **Downloads**.
3. Browser menu → **YouTube** for the YouTube switches.
</details>

<details>
<summary><b>Add accounts and pick the default</b></summary>

1. Settings → your accounts → **Add account**.
2. Settings → **Conuse** → **Accounts: order and default** → drag ☰ to reorder, tap ⭐ for the default.
</details>

<details>
<summary><b>Channel Tools</b></summary>

1. Settings → **Channel Tools** → pick a tool (e.g. **Bulk edit posts**).
2. Choose channels, set the change, check the **preview**, start. Read the report at the end.
</details>

<details>
<summary><b>CRM</b></summary>

1. Settings → **CRM** → switch it on and tick which accounts it covers.
2. **Today** shows who needs you; **People** lists everyone; **Send** sends to a group; **Settings** has reminders and welcome message.
</details>

<details>
<summary><b>Faster downloads</b></summary>

Settings → **Conuse** → **Parallel connections** → slide to 12. New downloads use it at once.
</details>

<details>
<summary><b>Backup</b></summary>

Settings → **Conuse** → **Backup and restore** → **Export backup file** (save it to Google Drive or your PC).
On a new phone: install, log in, **Restore**, then enter your AI keys again.
</details>

<details>
<summary><b>Share and Course Store</b></summary>

Tap the **share** icon (top of the chat list or Settings → Share) to send Conuse to a friend.
Tap the **shop** icon (it glows softly) to open the course store.
</details>

## 🔄 How updates work

- Conuse checks this GitHub page quietly (when you open it, at most every 6 hours, and once a day in the background).
- When a new version exists, a small green **↑ Update** badge appears next to the Telegram | Browser buttons.
  **Tap it** → Conuse downloads the right APK for your phone, checks its **SHA-256** and that it is signed with
  the same key, then Android shows its own **Install** screen. Your chats and logins stay.
- The first time, Android asks you to allow **"Install unknown apps"** for Conuse (once).
- **Long-press** the badge to hide it for that version. Settings → **Update** always shows everything:
  your version, the newest one, **What's New**, and the APK choice (Auto / Low-End / High-End / Universal).
- **Rollback:** Android cannot install an older version over a newer one. If a version has a problem, we publish
  a *rollback release* (the previous stable code with a new, higher build number). Settings → Update → **Install
  previous stable build** installs it like a normal update, keeping your data.
- After updating, **What's New** appears once.

## 🔧 Build from source

**You need:** JDK 17, Android SDK 36 + build-tools 36.0.0, NDK 27.2.12479018, CMake 3.22.1, ~60 GB free disk,
and **your own** Telegram `api_id` / `api_hash` from [my.telegram.org](https://my.telegram.org).

```bash
git clone --recurse-submodules https://github.com/Skseton007/Conuse.git
cd Conuse
cp local.properties.example local.properties      # then fill in sdk.dir, conuse.apiId, conuse.apiHash
git config core.hooksPath .githooks                # secret scan before every commit
./gradlew :TMessagesProj_App:assembleAfatDebug     # debug APK (package com.conuse.app.beta)
./gradlew :TMessagesProj:testDebugUnitTest         # unit tests
```

On Windows use `conuse-tools\build.ps1` (same tasks, `-Task …`). Release APKs need your own signing key:
see `keystore.properties.example`. Without one, builds use Android's standard debug key. The first full
build compiles a lot of native code and can take an hour or more.

**Never commit** keys, phone numbers, login sessions or `local.properties`. `conuse-tools/secret_scan.py`
blocks such commits; GitHub runs gitleaks on every push.

## ❓ FAQ and troubleshooting

<details>
<summary><b>Is Conuse safe? Is it official?</b></summary>

It is **not** official and not made by Telegram. It uses the Telegram API. The full source code is here, so
anyone can check it. It has no server; it talks only to Telegram (and to AI providers you add yourself).
</details>

<details>
<summary><b>"App not installed"</b></summary>

Try **Low-End** or **Universal** instead. If you had Conuse from another source, it was signed with a
different key: uninstall it first (you'll log in again).
</details>

<details>
<summary><b>Downloads are still slow</b></summary>

Set Parallel connections to 12. Telegram limits speed for accounts without Premium; Conuse helps up to that limit.
</details>

<details>
<summary><b>Messages arrive late</b></summary>

Settings → Conuse → Battery → keep the background connection on, and set Conuse's battery use to
"Unrestricted" in Android's settings (some phones freeze apps in the background).
</details>

<details>
<summary><b>Can I get banned?</b></summary>

Any unofficial client and any bulk tool carries some risk. Conuse respects Telegram's limits (slow pace,
flood-wait), but use bulk tools carefully and test on a test account first.
</details>

<details>
<summary><b>The Update badge never shows</b></summary>

Settings → Update → **Check for update**. It needs internet. If GitHub says "please wait", try again later.
</details>

## 📝 Changelog

See **[CHANGELOG.md](CHANGELOG.md)**. The same text is used for release notes and the in-app What's New.

## 🙏 Credits and license

- [Telegram-Android](https://github.com/TelegramMessenger/Telegram-Android) (GPL-2.0-or-later) — the base of this app.
- [Firefox GeckoView](https://mozilla.github.io/geckoview/) (MPL-2.0), [uBlock Origin](https://github.com/gorhill/uBlock) (GPL-3.0),
  [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0), [AndroidX Media3](https://github.com/androidx/media) (Apache-2.0),
  [Readability.js](https://github.com/mozilla/readability) (Apache-2.0) and the libraries Telegram uses (see their folders).

**License:** the source code is open under the **GNU GPL** — see [LICENSE](LICENSE) (GPL v2; Telegram's code is
"version 2 or later"). Because NewPipe Extractor is GPL-3.0, the built app as a whole is distributed under
**GPL-3.0**. If you share a modified APK, you must also share its source code. All original copyright notices
are kept. Conuse is not affiliated with Telegram, Mozilla, Google or YouTube.

🛍️ **Course Store:** <https://linktr.ee/coren0078>

⭐ **If Conuse helps you, please give this repo a star!** It helps others find it.

🤝 Want to help? Read **[CONTRIBUTING.md](CONTRIBUTING.md)**. Found a security problem? See **[SECURITY.md](SECURITY.md)**.

<img src="https://capsule-render.vercel.app/api?type=waving&color=0:2f8fe0,50:6a4bd8,100:3b1f8f&height=110&section=footer" width="100%" alt=""/>

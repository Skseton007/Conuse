# Contributing to Conuse

Thank you for helping! Small steps, simple words.

> **हिन्दी:** बग बताने, फ़ीचर सुझाने या कोड भेजने के लिए नीचे के आसान क़दम देखें। अपनी **ख़ुद की** `api_id`/`api_hash`
> इस्तेमाल करें और कभी भी key, फ़ोन नंबर या सेशन फ़ाइल commit न करें।

## 🐞 Report a bug

1. Open **Issues → New issue → Bug report**.
2. Fill in: phone model, Android version, which APK (Low-End / High-End / Universal), Conuse version
   (Settings → Update), the steps, what you expected and what happened.
3. Screenshots help, but **hide phone numbers, names, chats and usernames first**.

## 💡 Suggest a feature

1. **Issues → New issue → Feature request**.
2. Say what problem it solves and how you would use it.

## 🔧 Send code (fork → branch → pull request)

1. Click **Fork** (top right on GitHub).
2. Clone your fork with its submodules:
   ```bash
   git clone --recurse-submodules https://github.com/<your-name>/Conuse.git
   cd Conuse
   git config core.hooksPath .githooks      # turns on the secret scan before each commit
   ```
3. Make a branch: `git checkout -b fix-short-name`
4. Set up `local.properties` from `local.properties.example` with **your own** Telegram `api_id` / `api_hash`
   from <https://my.telegram.org>. Never use or share someone else's.
5. Make your change, build and test it (below).
6. Commit and push: `git push origin fix-short-name`
7. On GitHub, open a **Pull request** to `Skseton007/Conuse` `main` and fill in the checklist.

## 🏗️ Build locally

```bash
./gradlew :TMessagesProj:testDebugUnitTest         # unit tests (fast-ish)
./gradlew :TMessagesProj_App:assembleAfatDebug     # debug APK, package com.conuse.app.beta
```
Windows: `conuse-tools\build.ps1 -Task <task>`. The debug app installs **next to** a normal Conuse, so you can
test without touching your real accounts.

## 🎨 Code style

- New features go in their own package under `TMessagesProj/src/main/java/com/conuse/<feature>/`.
- Changes inside Telegram's own files stay **small** and are marked with a `// Conuse:` comment, so updates
  from Telegram stay easy.
- Pure logic (no Android) goes in a `core/` package with JUnit tests in `TMessagesProj/src/test/java/com/conuse/`.
- Every user-facing text: plain English; add Hindi with `com.conuse.ui.L.t("English", "हिन्दी")` where it helps.
- Respect Telegram's limits (no spam, flood-wait obeyed) and the Telegram API Terms of Service.

## ✅ Pull request checklist

- [ ] It builds (`assembleAfatDebug`) and unit tests pass.
- [ ] I tested it on a phone or emulator.
- [ ] Nothing that worked before is broken or removed.
- [ ] **No secrets**: no API keys, `api_hash`, bot tokens, passwords, keystores, `local.properties`.
- [ ] **No private data**: no phone numbers, names, usernames, chat text, session files, databases or logs.
- [ ] Screenshots (if any) have private data hidden.
- [ ] `CHANGELOG.md` has a line under **[Unreleased]** if users will notice the change.

## 📜 License

By sending code you agree that it is published under the project's license (GNU GPL, see [LICENSE](LICENSE)).

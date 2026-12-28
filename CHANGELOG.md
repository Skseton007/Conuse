# Changelog

All notable changes to Conuse are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow [Semantic Versioning](https://semver.org/).
The GitHub release notes and the in-app **What's New** screen use the same text.

## [Unreleased]

## [1.1.0] - 2026-12-28

### Added
- **Search all accounts**: one search box for chats, bots, groups, channels and messages of every account; a result opens in its own account.
- Two new buttons next to the title in the chat list: **Downloads** (every account in one list) and **Search all** (Share moved to the ⋮ menu).
- **Select many** posts: 10, 100, 1000, any number, or everything up to the newest, then forward them all; a long forward goes on after the app was closed.
- Forwards go out **without the sender's name** unless you turn it on.
- **Save mobile data** (Settings → Conuse → Battery): fewer automatic downloads, videos and GIFs play on tap, and YouTube
  stays at 480p or less while you are on mobile data. Off by default; your own auto-download settings are not changed.
- **Storage** page in Settings: see and delete downloaded media of one account, of all accounts, and of the browser, by hand.
- CRM: **Who got the welcome** shows who got it, who did not, and why.

### Fixed
- t.me links opened in the built-in browser open the chat in the app; a pasted link or @name is found by search; a short network failure is no longer shown as "no such username".
- The CRM welcome message now reaches everybody who writes for the first time and everybody who writes again after 7 quiet
  days, also when auto-reply is on, when the phone was offline or when Telegram asked to wait. It is sent once, never when
  you have already answered.
- CRM: "I don't want…" is recognised as a no, people taken out of a bulk message stay out, reminders due before an old backup
  was made no longer go out after a restore.
- After an update Conuse is connected at once, also when you do not open it.
- An account's customers, AI settings and schedules stay with that account when you log out and log in with another one.
- Downloads made by a form or behind a one-time link work; copying posts never doubles a batch after a dropped connection.
- "Needs you" opens the chat also when it belongs to another account. The download manager no longer redraws every second.
- Conuse no longer keeps the processor busy after you close it (an animation clock never stopped).
- The chat list no longer keeps the processor busy when it is only lying open: animated emoji in the rows and the glow of
  an animated button rest after 20 seconds without a touch and go on with the next touch.
- Closed screens no longer stay in memory (one listener was never removed), and picture caches are emptied one minute
  after you leave Conuse.

### Changed
- Only the open account and the CRM's accounts stay connected in the background; the others sleep, unless a download, upload
  or channel job is running. Their messages arrive when you open them.
- The app's cache is cleared every night at midnight. Downloaded media is never touched by it.
- Updates download only the changed parts of the app. The app itself is about 12 MB smaller; the ad blocker is fetched from
  Mozilla when the browser starts for the first time.
- The open account loads first, the others right after the first screen; a speed profile makes the first start after an update faster.
- The open browser tab lives for 10 minutes after you leave Conuse, and is never frozen during an upload or a payment. Other
  tabs that play nothing are frozen after one minute (five minutes after a paused video) and
  open again where you were, videos included. Tabs with playing sound, private tabs and sites on your "never sleep" list stay.

## [1.0.0] - 2026-12-16

First public release.

### Added
- **Share** button in the chat list's top bar and in Settings.
- **Settings → Update**: check for new versions, update in one tap, What's New, and Rollback.
- A small **Update** badge next to the Telegram | Browser buttons when a new version is out.
- The **Telegram | Browser** switcher is now two clear buttons: one tap switches.
- **Switcher position** (Settings → Conuse): simple Top / Bottom buttons.
- **Parallel connections** now apply to every big download (before, some downloads ignored the setting).
- Built-in browser: websites can no longer open the Play Store or other apps by themselves (only after your tap).

### Included from earlier private builds
- AI auto-reply with many AI providers and instant failover between keys, AI consent, "Needs you" list.
- Built-in browser (Firefox GeckoView) with uBlock Origin, extensions, YouTube section, downloads.
- Channel Tools, CRM, scheduled messages, quick replies, backup and restore, fingerprint app lock.
- Up to 1000 accounts with drag-to-reorder and a default account, hide stories, unlimited pins,
  daily cache cleaning, battery-friendly background connection.

[Unreleased]: https://github.com/Skseton007/Conuse/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/Skseton007/Conuse/releases/tag/v1.1.0
[1.0.0]: https://github.com/Skseton007/Conuse/releases/tag/v1.0.0

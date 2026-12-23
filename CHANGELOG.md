# Changelog

All notable changes to Conuse are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow [Semantic Versioning](https://semver.org/).
The GitHub release notes and the in-app **What's New** screen use the same text.

## [Unreleased]

### Added
- **Save mobile data** (Settings → Conuse → Battery): fewer automatic downloads, videos and GIFs play on tap, and YouTube
  stays at 480p or less while you are on mobile data. Off by default; your own auto-download settings are not changed.

### Fixed
- Conuse no longer keeps the processor busy after you close it (an animation clock never stopped).
- The chat list no longer keeps the processor busy when it is only lying open: animated emoji in the rows and the glow of
  the shop button rest after 20 seconds without a touch and go on with the next touch.
- Closed screens no longer stay in memory (one listener was never removed), and picture caches are emptied one minute
  after you leave Conuse.

### Changed
- Browser tabs that play nothing are frozen one minute after you leave Conuse (five minutes after a paused video) and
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

[Unreleased]: https://github.com/Skseton007/Conuse/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/Skseton007/Conuse/releases/tag/v1.0.0

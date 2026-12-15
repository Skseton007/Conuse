# Security policy

> **हिन्दी:** सुरक्षा की कोई समस्या मिले तो उसे पब्लिक issue में न लिखें। GitHub पर **Security → Report a vulnerability**
> से निजी तौर पर बताएँ। कभी भी अपना सेशन, OTP, API key या नंबर वाला स्क्रीनशॉट कहीं पोस्ट न करें।

## Report a vulnerability privately

Please **do not** open a public issue for security problems.

1. Open the repository on GitHub → **Security** tab → **Report a vulnerability**.
2. Describe the problem, the Conuse version (Settings → Update), and steps to reproduce.
3. We will answer there. Other contact: <https://linktr.ee/coren0078>

## Supported versions

| Version | Supported |
|:--|:--:|
| Latest release (see [Releases](https://github.com/Skseton007/Conuse/releases/latest)) | ✅ |
| Older releases | ❌ — please update first (Settings → Update) |

## Keep yourself safe

- **Never** post or send anyone: Telegram login codes (OTP), 2-step passwords, session files, AI provider API
  keys, bot tokens, or screenshots that show phone numbers.
- Download Conuse **only** from this repository's Releases page. Check the SHA-256 shown there.
  Conuse's in-app updater checks SHA-256 and the signing key by itself.
- Conuse is an **unofficial** client built on the open-source Telegram-Android code. It uses the Telegram API and
  is not made, endorsed or certified by Telegram. It has no server of its own.

## What Conuse does with your data

- Telegram sessions stay on your phone; chats stay on Telegram's servers.
- AI keys are encrypted with the Android Keystore and never put in backups.
- Message text goes to an AI provider **only** when auto-reply is on and that person agreed; only to the provider
  whose key you added.

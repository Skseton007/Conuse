#!/usr/bin/env python3
"""Conuse secret / private-data scanner (pre-commit hook + manual full scan).

    python conuse-tools/secret_scan.py            # every file git would commit (tracked + new, not ignored)
    python conuse-tools/secret_scan.py --staged   # only staged files (the pre-commit hook uses this)

Finds: private keys, API keys/tokens (Telegram bot, api_hash, OpenAI, Anthropic, Groq, Gemini/Google,
xAI, Hugging Face, GitHub, Slack, AWS), passwords in config, phone numbers, UPI IDs, e-mail addresses,
risky files (keystores, databases, logs, sessions, .env, local.properties) and, optionally, YOUR OWN
private words (names, numbers, usernames, channel names) from a list kept OUTSIDE the repo:
    set CONUSE_PRIVATE_WORDS=C:\\path\\outside\\repo\\private-words.txt   (one word or phrase per line)

Prints file:line and the KIND of finding, never the secret itself. Exit code 1 = something found.
Known harmless matches are listed in conuse-tools/secret_scan_allow.txt ("path-glob  rule").
"""
import fnmatch
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

KEY_RULES = [
    ("private-key", re.compile(r"-----BEGIN (?:RSA |EC |DSA |OPENSSH |ENCRYPTED )?PRIVATE KEY-----")),
    ("google-api-key", re.compile(r"AIza[0-9A-Za-z_\-]{35}")),
    ("github-token", re.compile(r"\b(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{50,})")),
    ("anthropic-key", re.compile(r"\bsk-ant-[A-Za-z0-9_\-]{20,}")),
    ("openai-key", re.compile(r"\bsk-(?:proj-|svcacct-)?[A-Za-z0-9]{32,}")),
    ("groq-key", re.compile(r"\bgsk_[A-Za-z0-9]{40,}")),
    ("xai-key", re.compile(r"\bxai-[A-Za-z0-9]{40,}")),
    ("huggingface-token", re.compile(r"\bhf_[A-Za-z0-9]{30,}")),
    ("slack-token", re.compile(r"\bxox[baprs]-[A-Za-z0-9-]{10,}")),
    ("aws-key", re.compile(r"\bAKIA[0-9A-Z]{16}\b")),
    ("telegram-bot-token", re.compile(r"\b\d{8,10}:AA[A-Za-z0-9_\-]{33}\b")),
    ("telegram-api-hash", re.compile(r"(?i)api_?hash\W{0,4}[=:]\W{0,4}[0-9a-f]{32}\b")),
    ("secret-json-field", re.compile(r'"(?:client_secret|api_key|private_key|secret_key|access_token)"\s*:\s*"(?!YOUR_)[^"]{16,}"')),
    ("password-in-config", re.compile(r"(?i)\b(?:password|passwd|pwd|store_?password|key_?password)\b\s*[=:]\s*['\"]?(?!change-me|<|\$|android\b|\{|none\b|null\b|false\b|true\b)[^\s'\"]{6,}")),
]

PRIVATE_RULES = [
    ("phone-number", re.compile(r"(?<![\w.])\+(?:91|880|1|44|7|971|92|977)[\s\-]?\(?\d{2,5}\)?[\s\-]?\d{3,5}[\s\-]?\d{3,5}(?![\w.])")),
    ("upi-id", re.compile(r"\b[\w.\-]{3,}@(?:ok(?:axis|sbi|hdfcbank|icici)|ybl|ibl|axl|paytm|upi|apl|yapl|fbl|jio|airtel|freecharge)\b", re.I)),
    ("email", re.compile(r"\b[\w.+\-]+@(?:gmail|yahoo|outlook|hotmail|proton|icloud|rediffmail)\.[a-z.]+\b", re.I)),
]

RISKY_FILES = ["*.jks", "*.keystore", "*.p12", "*.pfx", "*.pem", "*.key", "*.env", ".env", ".env.*", "*.session",
               "*.db", "*.sqlite", "*.sqlite3", "*.log", "local.properties", "keystore.properties",
               "tgnet.dat", "*.hprof", "google-services.real.json", "*-private-words.txt", "private-words.txt"]
RISKY_ALLOW = ["*.example"]
# rules that only make sense in config / text files (in source code "password" is mostly a variable name)
CONFIG_ONLY = {"password-in-config"}
CONFIG_EXT = {".properties", ".gradle", ".kts", ".xml", ".json", ".yml", ".yaml", ".env", ".txt", ".md", ".cfg", ".ini", ".toml", ""}
FAKE_GOOGLE_KEY = "AIzaSy" + "0" * 33  # placeholder in google-services.json

TEXT_EXT = {".java", ".kt", ".kts", ".gradle", ".xml", ".json", ".md", ".txt", ".properties", ".py", ".ps1", ".sh",
            ".yml", ".yaml", ".js", ".css", ".html", ".cfg", ".toml", ".pro", ".c", ".cpp", ".h", ".cc", ".mk",
            ".cmake", ".bat", ".csv", ".ini", ".attheme", ".svg", ""}


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace").stdout


def files(staged):
    if staged:
        return [f for f in git("diff", "--cached", "--name-only", "--diff-filter=ACMR").splitlines() if f]
    tracked = git("ls-files").splitlines()
    new = git("ls-files", "--others", "--exclude-standard").splitlines()
    return sorted(set(f for f in tracked + new if f and os.path.exists(os.path.join(ROOT, f))))


def load_allow():
    allow = []
    p = os.path.join(ROOT, "conuse-tools", "secret_scan_allow.txt")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            line = line.split("#", 1)[0].strip()
            if line:
                parts = line.split()
                allow.append((parts[0], parts[1] if len(parts) > 1 else "*"))
    return allow


def allowed(allow, path, rule):
    return any(fnmatch.fnmatch(path, g) and (r == "*" or r == rule) for g, r in allow)


def private_words():
    p = os.environ.get("CONUSE_PRIVATE_WORDS")
    if not p or not os.path.exists(p):
        return []
    words = []
    for line in open(p, encoding="utf-8"):
        w = line.strip()
        if w and not w.startswith("#"):
            words.append(w.lower())
    return words


def main():
    staged = "--staged" in sys.argv
    allow = load_allow()
    words = private_words()
    found = []
    for f in files(staged):
        name = os.path.basename(f)
        if any(fnmatch.fnmatch(name, g) for g in RISKY_FILES) and not any(fnmatch.fnmatch(name, g) for g in RISKY_ALLOW):
            if not allowed(allow, f, "risky-file"):
                found.append((f, 0, "risky-file"))
        ext = os.path.splitext(f)[1].lower()
        if ext not in TEXT_EXT:
            continue
        path = os.path.join(ROOT, f)
        try:
            if os.path.getsize(path) > 3 * 1024 * 1024:
                continue
            text = open(path, encoding="utf-8", errors="ignore").read()
        except OSError:
            continue
        for n, line in enumerate(text.splitlines(), 1):
            for rule, rx in KEY_RULES + PRIVATE_RULES:
                if rule in CONFIG_ONLY and ext not in CONFIG_EXT:
                    continue
                m = rx.search(line)
                if not m or allowed(allow, f, rule):
                    continue
                if rule == "google-api-key" and all(k == FAKE_GOOGLE_KEY for k in rx.findall(line)):
                    continue
                found.append((f, n, rule))
            if words:
                low = line.lower()
                for w in words:
                    if w in low and not allowed(allow, f, "private-word"):
                        found.append((f, n, "private-word"))
                        break
    for f, n, rule in found:
        print(f"{f}:{n}: {rule}")
    print(f"secret_scan: {len(found)} finding(s)" + ("" if words else "  (no private word list set: CONUSE_PRIVATE_WORDS)"))
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())

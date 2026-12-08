# Güvenlik / Security

Bir güvenlik açığı bulursan lütfen herkese açık issue açma; GitHub'ın
**Security → Report a vulnerability** (private vulnerability reporting) özelliğini kullan.

If you find a vulnerability, please don't open a public issue. Use GitHub's
**Security → Report a vulnerability** (private vulnerability reporting) instead.

## Tasarım gereği / By design

- Sonda only **reads** from the phone under test; checks never change settings or delete data.
- No network traffic leaves the local network. There is no analytics, no telemetry, no server.
- The ADB RSA key and certificate live in the app's private storage and are excluded from backups.
- Release builds contain no exported components except the launcher activity. The debug-only
  `Relay` receiver (used for development over USB) lives in `app/src/debug` and is guarded by
  `android.permission.DUMP`, which only the adb shell holds.
- ADB over TLS: libadb-android accepts the target's self-signed certificate (Android lint reports this as
  `TrustAllX509TrustManager`). This matches how ADB works: trust comes from the one-time pairing code
  (SPAKE2) and the stored key pair, not from a certificate authority. Only pair with phones in front of you.
- Text read from the target phone is treated as data; when part of it is reused in a shell command
  on that phone it is validated against a strict pattern first.

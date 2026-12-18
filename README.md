# KalPlan · Android test build

KalPlan reviews appointment requests in an Android 8+ Material 3 dispatcher. Use synthetic mail and a test mailbox before live use. Test builds may be signed with a different temporary CI key. Prefer a separate Android test profile. Uninstallation clears local data.

## Start

- **Demo** adds four synthetic examples. Requests and Unclear have separate histories. Open a card for guided field mappings, score, timing, travel, reply and hold.
- **Paste text** accepts up to 32,000 characters including subject. **Open EML** accepts files up to 2 MiB. Check the preview and analyse. Times are Europe/Berlin, numeric dates day first.
- Swipe is optional. Swipe right to review, left to defer. Reopen deferred requests from History.
- **Simulation is on by default.** Choose an appointment, compose a reply and confirm twice. A simulated acceptance supports a local tentative hold. Check the other overlapping demo appointment. A hold is never a confirmed job.
- Calendar permission is optional for simulations. Select calendars, private fields and a writable target under Calendar. Android calendars synced by other apps can be used. The app does not directly sync CalDAV.
- Change label weights in Settings with one rule per line, e.g. Praxis+Berlin;30;90. Sender preference, age, duration and confidence contribute separately. Set hourly rate, billing increment, travel rate and distance cost to see a breakdown.

## Connections

- Add one or more test accounts with IMAP over implicit TLS 993, SMTP over TLS 465 or mandatory STARTTLS 587. Use the same email address and app password for both. Separate folder paths with semicolons.
- Microsoft OAuth requires your own public client registration, redirect cc.stkmn.kalplan:/oauth and delegated IMAP and SMTP scopes. Availability depends on tenant settings. No bundled client identity. Google accounts require an app password where permitted.
- Manual sync is the initial mode. Optional scheduled sync can be paused by weekday or date. 5–14 minutes uses best-effort jobs and 15+ minutes uses periodic work. No exact timing. Each poll considers 30 latest envelopes per folder, 60 new messages per run and 300 local records for sync. No historical mailbox migration. Attachments are opened manually via other apps for supported types only.
- **SMTP is real when simulation is off.** Configure a test recipient first. If empty, delivery goes to the original sender. Check the displayed destination, subject and content before both confirmations. There is no automatic send or retry. A pending result requires manual investigation before resetting. Only an explicit live acceptance can be followed by a real tentative hold in the selected calendar. No IMAP message flags, moves or deletion.
- Local records and credentials use Android Keystore and AES-GCM. Settings include retention for completed items. Local holds are retained. External viewers receive read access to a temporary file in private cache. Widgets show counts and neutral row labels. Five rapid taps on the credit enable diagnostic mode and reset simulation. Copy only redacted diagnostics.
- Offline estimates use coordinates or user-maintained postal code and place mappings. Online route lookup is manual, uses the Android geocoder and OSRM public routing service and shares locations. Use only non-sensitive examples. No cloud AI and no automatic route lookup.
- This is a beta. Check extracted fields against the original. No guarantee of delivery, travel feasibility or recognition completeness.

## Development

Run ./gradlew :app:testDebugUnitTest :app:assembleDebug with JDK 17 and Android SDK 37. The Android workflow also starts an API 35 emulator for a synthetic smoke test. See docs for the original architecture and background.

# KalPlan

KalPlan is an Android app for safely processing appointment and job requests from email folders.

It is designed to extract requests from IMAP mail, compare them with selected Android calendars, rank them, optionally estimate value and travel feasibility, and help the user accept or decline them without unsafe automation.

## Status

**0.2 test build. Use synthetic mail and test accounts only.**

In Requests, tap Example then Analyse, paste text, or open an EML (2 MiB maximum).
Reviews use Europe/Berlin and day-first numeric dates. Check Unclear for ambiguous results.
Review the original text, correct it and analyse again. Quoted replies can be excluded.
Settings supports one manual IMAP session (implicit TLS, port 993, app password).
The last 20 envelopes load first. Selecting an envelope fetches its contents read-only.
Disconnect after use. Passwords, reviews (up to 50) and drafts are session-only.
Only the appearance preference persists. Calendar access is optional and read-only.
Select visible calendars and check an individual slot for overlaps. An unknown duration
uses 60 minutes for this check. Results are snapshots, with no travel guarantee.
No background sync, AI, SMTP, calendar writes, notifications or widget in this build.
Drafts simulate replies. Do not rely on these results for booking decisions.

The repository currently contains:
- Android 8+ project base.
- Jetpack Compose + Material 3.
- German and English resources.
- Dispatcher navigation shell.
- Material You / preset theme foundation.
- domain models with multiple labels.
- tested duration fallback policy.
- tested offline rough-distance estimator.
- protocol ports for mail/calendar/routing/AI.
- Angus Mail session configuration with strict TLS/XOAUTH2 modes.
- CI and dependency update configuration.

Manual IMAP reads only. Sending and calendar writes are disabled.

## Core safety model

- no autonomous mail replies.
- Accept/Decline always require explicit user interaction.
- productive sending will require a second confirmation.
- calendar is rechecked immediately before sending.
- a sent acceptance can create only an optional reservation, not a booked job.
- V1 mail processing is server-side read-only.
- no permanent mail deletion.
- routing is manual only.
- cloud AI is opt-in only.

## Offline rough travel estimate

KalPlan can estimate rough proximity without contacting a routing provider.

A local postcode/city index resolves approximate centroids. KalPlan then calculates straight-line distance and a conservative travel-time range.

Example intent:
- Dortmund to Bochum is recognized as much closer than Dortmund to Euskirchen.
- no API quota is consumed.
- no customer location is sent to a third party.

The result is explicitly shown as an offline estimate, not a route.

See [docs/OFFLINE_PROXIMITY.md](docs/OFFLINE_PROXIMITY.md).

## Protocol libraries

KalPlan avoids custom protocol implementations.

Current base:
- IMAP/SMTP/MIME: Eclipse Angus Mail.
- background work: AndroidX WorkManager.
- Android calendar: CalendarContract adapter planned.

Later:
- OAuth via maintained provider/native libraries.
- CalDAV via dav4jvm / DAVx5 ecosystem libraries where suitable.

See [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md).

## Duration fallback

When duration cannot be extracted:

1. profile override.
2. highest-priority label override.
3. global default of 60 minutes.

If equal-priority labels specify different durations, the longer duration wins conservatively.

## UI

Design direction: **Dispatcher + Timeline**.

- compact request list.
- multiple labels per request.
- timeline in request detail/calendar context.
- Swipe is an alternate triage view.
- no prominent Today section.
- Material You or editable KalPlan presets.
- reservations use a light, low-saturation ghost appearance.

## Build

Requirements:
- JDK 17.
- Gradle Wrapper 9.6.
- Android SDK 37.

Commands:

~~~bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
~~~

CI uses the same Gradle version.

## Project structure

~~~text
app/src/main/java/cc/stkmn/kalplan/
  core/
  domain/
    model/
    policy/
    port/
    proximity/
  infrastructure/
    mail/
  ui/
docs/
~~~

Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/SECURITY.md](docs/SECURITY.md) before adding network or write operations.


## Extraction pipeline

KalPlan now contains a deterministic extraction core inspired by ShareParser's profile/rule architecture.

Implemented:
- versioned data-only profiles.
- matchers for sender, subject, body and combined content.
- ordered extractors with capture groups and transformations.
- guided rules created from example lines or selections.
- Unicode/HTML-mail text normalization.
- German and English date/time parsing.
- relative dates and weekdays.
- duration parsing.
- multiple date candidates without assuming recurrence.
- explicit alternative/multiple/unclear date relations.
- suspicious explicit-year warnings without silent correction.
- online/onsite/hybrid classification.
- local street/postcode/city heuristics.
- multiple simultaneous labels.
- extraction confidence, evidence and review issues.
- separate READY / USER_CHOICE_REQUIRED / UNCLEAR disposition.

See [docs/EXTRACTION_PROFILES.md](docs/EXTRACTION_PROFILES.md).

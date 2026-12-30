# Phone Guard

Phone Guard is a standalone native Android anti-theft / anti-tampering utility with six protection modes: Table, Pocket, Bag, Charging, Accessory and Journey.

**Version truth: 0.9.7 / versionCode 10**

## Factory baseline

- App Factory Core: `7b84e33df715cf2a48bda7c7495d0690819bff0f`
- Master: v26.6
- Golden Index: v23
- Tabletop donor: `riccardopinato/Tabletop-Motion-Alarm@9e67bcbd84e8add7d183349644d3f6f6bbe9ffe0`
- Pocket Guard / Pockara donor: `riccardopinato/Pocket-Guard@b7b1c74de66e047c32083365b44561e42237b4fc`
- Luminous Circle: pattern donor for hardened strobe / visual escalation; canonical source commit not available.

Donors are provenance only. Phone Guard has no runtime dependency on donor apps.

## Protection modes

- **Table** — calibrated motion protection for a phone left on a surface.
- **Pocket** — proximity + accelerometer protection, with optional light/rotation corroboration.
- **Bag** — accelerometer plus real light or gyroscope evidence.
- **Charging** — external-power protection for a phone left charging; cable/power removal enters owner verification and can trigger the alarm.
- **Accessory** — protects connected wired, USB or Bluetooth audio outputs; removal of a protected accessory enters owner verification and can trigger the alarm.
- **Journey** — time-bounded Pocket or Bag protection.

All modes run through one authoritative `ProtectionForegroundService`.

## 0.9.3 Market Value Pack

0.9.3 established Charging Guard, charging auto-arm, Quick Settings tile, widget/shortcut activation, owner grace, presets, per-mode outputs, Protection Check and Event Evidence 2.0.

## 0.9.4 Market Value Pack 2

0.9.4 completes every post-0.9.3 feature rated at least 8/10 in the product audit:

- **Accessory Guard** using Android audio-device connection state only; Phone Guard never records microphone audio;
- deterministic **Smart Arm** that checks external power, connected audio accessories and a short local sensor sample before routing the chosen mode through the same activation policy;
- **Live Guard Test** for Table, Pocket, Bag, Charging, Accessory and the selected Journey detector without arming full alarm outputs;
- **Sensitivity Advisor** that measures local sensor noise and proposes Table plus Pocket/Bag settings; changes are applied only after explicit user confirmation;
- **Protection Center** with security/capability checks, OEM guidance, battery-optimization state, Android process-exit diagnostics and complementary Android theft-protection guidance;
- **custom per-mode alarm audio** via a persistable Android document URI with automatic fallback to the built-in siren;
- **pre-alarm signal** per mode: silent, vibration or beep;
- **alarm output duration** per mode: 30 seconds, 1 minute, 3 minutes or until disarmed; expiry stops outputs only and never authenticates or disarms the incident;
- **Incident Sessions** derived from the existing local event history, with a local text report that can be shared through Android.

## 0.9.5 Adaptive Auto Guard — software scope

Auto Guard is **OFF by default**. After an explicit user opt-in, the existing single foreground protection service can remain in a visible standby. Following a new screen-off cycle it periodically evaluates local motion, light and proximity without GPS; a high-evidence covered moving phone can propose Pocket or Bag, and a stable visible surface may propose Table only after a user-selected 1/3/5/10/15-minute idle period (default 3). Sampling is bounded and event-driven; no claim of a measured battery percentage or 99% classification accuracy is made.

Optional Activity Recognition (walk/run/bicycle/vehicle/still) supports, but never independently determines, the classification. It requires a separate runtime permission on supported Android versions and Google Play services; if unavailable, sensor-only evaluation remains possible. It does not collect position, routes, or locations.

All automatic candidates still pass the central activation security/capability policy and existing real sensor calibration. Waking the screen aborts a pending automatic activation but never disarms an already armed, owner-check or triggered session. After manual disarm Auto Guard requires a new screen-off cycle. The Profile shows runtime standby status; the service also provides a visible notification. Charging auto-arm continues sharing the same foreground-service owner.

**Software candidate, not physically certified:** real-device accuracy, battery overhead, OEM screen-off/Doze, permissions and reboot survival, Google Play foreground-service policy, and real alarm false positives still require signed exact-artifact tests on Pixel, Samsung and Xiaomi/Redmi.

## Reliability invariants

- local-first / offline-first;
- capability support must match a reachable detector path;
- Pocket/Bag calibration requires live evidence from required sensors;
- Charging requires real external power at manual arm time;
- Accessory requires a real supported audio output at manual arm time and monitors only the accessories present when protection begins;
- Smart Arm is deterministic and can never bypass the common SecurityHealth, capability, permission or recovery policy;
- Charging auto-arm is explicit opt-in and keeps a visible foreground standby instead of relying on an unreliable manifest power receiver;
- one foreground-service owner;
- every external activation surface uses the shared activation policy;
- Tile/widget/shortcut never bypass PIN or strong-biometric disarm;
- Journey expiry never disarms OWNER_CHECK or TRIGGERED;
- within one boot, Journey duration is governed by monotonic elapsed time so wall-clock changes cannot alter the session;
- wake-lock use is capability-aware; Charging, Accessory monitoring and charging auto-arm standby do not hold the sensor CPU lease;
- no UI may claim protection without a real active runtime state;
- force-stop, OEM background restrictions and hardware limitations are never represented as guaranteed-survival cases.

## Alarm escalation

Alarm outputs are owned by one `AlarmOutputController` and may now be configured per protection mode:

- siren;
- vibration;
- configurable LED strobe, 0.5–3.0 Hz;
- alarm-stream target volume;
- warning screen and temporary brightness;
- optional custom alarm audio per mode with built-in siren fallback;
- selectable pre-alarm signal;
- selectable output duration that never ends owner-authentication requirements.

The alarm-volume lease is acquired **only when alarm outputs actually start**. Merely arming, monitoring or waiting in charging auto-arm standby does not change the user's alarm volume. Restoration is ownership-aware and does not overwrite a manual user volume change.

## Security

- PBKDF2-HMAC-SHA256, 210,000 iterations;
- random 16-byte salt;
- Android Keystore HMAC key;
- constant-time verifier comparison;
- no raw PIN persistence;
- persistent escalating rate limit;
- malformed PIN attempts participate in rate limiting;
- PIN verification is serialized to prevent concurrent-attempt races;
- BIOMETRIC_STRONG is optional owner proof;
- ACTION_USER_PRESENT is never authentication;
- quick surfaces can arm only after activation-policy checks and cannot directly disarm.

## Data

No account, proprietary backend, analytics, ads, location collection, audio recording, photo capture or video capture exists in the current source tree. Sensor, power and audio-device connection processing plus event history are local. Accessory Guard observes only audio-device presence/removal and never captures audio content.

PIN verifier data, runtime protection state, alarm-volume lease and event history are excluded from Android backup/device transfer. Non-sensitive preferences include presets, grace, per-mode output configuration, charging auto-arm and explicit opt-in Adaptive Auto Guard controls.

## Automated validation

The exact source SHA is gated by:

- JVM unit tests;
- release lint;
- debug APK;
- androidTest APK;
- release APK;
- release AAB;
- emulator instrumentation;
- source/release-truth guard.

The signed INTERNAL lane additionally verifies the APK/AAB signing certificate and generates artifact hashes.

## Certification boundary

0.9.5 adds Adaptive Auto Guard to the pre-1.0 software candidate. The previous signed 0.9.4 artifact remains unchanged.

Automated gates do not certify physical Charging/Accessory behavior, Smart Arm context quality, Live Guard Test behavior, Tile/widget launcher behavior, OEM background survival, real custom-audio/flash/volume/DND behavior or sensor false-positive/negative behavior. Those remain part of the exact-artifact physical matrix.

Phone Guard must not be labelled fully CERTIFIED until the physical Pixel/Samsung/Xiaomi evidence is complete.

## 0.9.6 stabilization / UX audit
- Strict fail-closed filtering of malformed Auto Guard readings and stabilizer inputs.
- Charging-standby start reconciles previously persisted protected sessions before showing standby.
- Home surfaces Smart Arm earlier and collapses technical sensitivity/output controls behind an explicit advanced action.
- Six-mode onboarding is accurate in all five locales.
- No new runtime dependency or permission request. Exact-artifact physical evidence remains mandatory.


## 0.9.7 Trust-first Home (source candidate)
- A truthful DISARMED hero, Smart Arm as primary action, and manual selected-mode activation immediately available.
- Smart Arm permission recovery for the actual selected context (camera torch and notifications) and explicit decision explanation.
- Auto Guard settings accessible from Home with clear foreground-standby-vs-armed distinction and opt-in controls.
- Existing presets, all modes and advanced settings remain accessible; existing data and engine preserved.
- Physical Android tests and Play policy review remain required.


### 0.9.7 final nonphysical improvements
- Compose-only illustrated onboarding in all five locales.
- Home and Profile lead to the same Auto Guard settings, without duplicating consent logic.
- Alarm-only history filter, count and delete confirmation; JVM view-model/filter tests.
- Smart Arm refuses malformed readings and more strictly distinguishes dark bag/visible surface evidence.
- Listing/FGS/privacy draft package is provided for later publication review, not automatically submitted.


## Template Notion — ricerca

[Catalogo per Phone Guard](docs/TEMPLATE_NOTION/README.md), senza nuove funzionalità integrate.

## Google Play P2 — bozza descrizioni (10/12/2026)

- [Scheda Store IT/EN in bozza](release-kit/PLAY_LISTING_DRAFT.md): testo riferito a `main` 0.9.7, non approvato dal titolare né da Play Console.
- [Registro di obblighi specifici](release-kit/PLAY_PREPARATION.md): FGS specialUse, permessi, prove OEM, privacy e dati, firma e invio Play ancora da verificare.
- Il manifest Release Kit collega la bozza ma mantiene tutti i gate applicabili a `NOT_VERIFIED`.

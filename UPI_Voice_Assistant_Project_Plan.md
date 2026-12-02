# UPI Voice Assistant — Project Plan

> **The single source of truth.** Every decision, feature, and milestone for this project lives here.  
> Follow this document from first commit to final APK on Dad's phone.

---

## 1. Project Identity

| Field | Value |
|-------|-------|
| **App name** | UPI Voice Assistant |
| **Package** | `com.example.upivoice` |
| **What it does** | Listens for GPay / PhonePe payment notifications → speaks the amount aloud → shows its own notification → tracks 24-hour activity |
| **Who it's for** | Dad — shop owner who can't watch the phone while serving customers |
| **Why not an existing app** | Dad doesn't trust third-party payment-announcer apps with notification access |
| **Device** | Xiaomi Poco F5 (HyperOS / Android 14–15+) · Redmi Note 10 Pro Max (MIUI 14 / Android 13) |
| **Distribution** | Private signed APK — no Play Store |
| **Cost** | Zero — no cloud, no paid APIs, no subscriptions |

---

## 2. What This App Is NOT

- ❌ Not a payment processor, router, or verifier
- ❌ Not a bank statement or accounting ledger
- ❌ Not an SMS reader — SMS is never an input
- ❌ Does not use AccessibilityService, screen scraping, root, or hidden APIs
- ❌ Does not guarantee announcements if the payment app hides the amount or Android suppresses the notification
- ❌ Never displays "verified payment" or "money credited" — only "payment notification received"

---

## 3. Settled Decisions

Every design choice is finalized. No open questions remain before coding.

| # | Decision | Answer | Rationale |
|---|----------|--------|-----------|
| 1 | Payment apps | **Google Pay + PhonePe** | Only apps Dad uses. Paytm dropped. |
| 2 | GPay package | `com.google.android.apps.nbu.paisa.user` | Consumer variant (not Business) |
| 3 | PhonePe package | `com.phonepe.app` | Standard PhonePe |
| 4 | Languages | **Hindi (primary), English, Bengali** | Dad's preference; Bengali is stretch if TTS quality is poor |
| 5 | Hindi phrase | `"[amount] rupaye praapt hue"` | Natural Hindi |
| 6 | English phrase | `"Received [amount] rupees"` | Clear and short |
| 7 | Bengali phrase | `"[amount] taka pawa giyeche"` | Natural Bengali |
| 8 | Android target | `minSdk 26 · targetSdk 37 · compileSdk 37` | Supports Android 8.0 through latest Android 17 (Poco F5 + Redmi) |
| 9 | Audio stream | `STREAM_ALARM` | Plays even in DND — shop must hear it |
| 10 | Foreground service type | `specialUse` (`FOREGROUND_SERVICE_SPECIAL_USE`) | Required by `targetSdk 34+`; avoids Android 15+ `BOOT_COMPLETED` & 6h timeout blocks |
| 11 | Dedup primary window | 60 seconds (same notification key) | Prevents re-announcement on notification update |
| 12 | Dedup fallback window | 15 seconds (same package + same amount) | Catches remove-and-repost patterns |
| 13 | Speech queue max | 10 items → then batch mode | Festival rush safety valve |
| 14 | Data retention | 48 hours in Room, cleanup every 6 hours | Buffer beyond the 24-hour display window |
| 15 | Amount bounds | ₹1 – ₹10,00,000 | Reject zero, negative, and unreasonably large |
| 16 | Audio routing | Respect system routing | Speaker unless BT/earphones connected |
| 17 | UI framework | Jetpack Compose + Material 3 | Modern, state-driven, small codebase |
| 18 | Persistence | Room (events) + DataStore (settings) | Structured + lightweight |
| 19 | Async | Kotlin Coroutines + Flow | Clean event streams, no callback hell |
| 20 | Internet permission | **None** | Local-only processing. TTS voice packs downloaded via Google TTS app's own permission. |

---

## 4. Architecture

### 4.1 System Flow

```mermaid
flowchart LR
    A["Customer pays\n(scans QR)"] --> B["GPay / PhonePe\nposts notification"]
    B --> C["Android OS\ndelivers to Listener"]
    C --> D["Our App\nprocesses event"]
    D --> E["📢 Speaks amount"]
    D --> F["🔔 Posts notification"]
    D --> G["💾 Stores in Room"]
    G --> H["📊 24-hour view"]
```

### 4.2 Internal Component Architecture

```mermaid
flowchart TD
    subgraph INGRESS["① Notification Ingress"]
        NLS["PaymentNotificationListener\n(NotificationListenerService)"]
        FS["ForegroundService\n'UPI Voice Assistant is active'"]
        BR["BootReceiver\n(restarts on reboot)"]
    end

    subgraph PROCESSING["② Processing Pipeline"]
        REG["PaymentAppRegistry\n(GPay + PhonePe allowlist)"]
        GA["GooglePayAdapter\n(app-specific parser)"]
        PA["PhonePeAdapter\n(app-specific parser)"]
        VAL["PaymentEventValidator\n(type, amount, currency, bounds)"]
        DD["DeduplicationStore\n(key 60s + fallback 15s)"]
    end

    subgraph STORAGE["③ Local Storage"]
        ROOM["Room Database\n(PaymentEvent table)"]
        DS["DataStore Preferences\n(language, toggles, rate)"]
    end

    subgraph OUTPUT["④ User-Facing Output"]
        SQ["SpeechQueue\n(max 10 → batch)"]
        TTS["Google TTS\n(Hindi / English / Bengali)"]
        AP["AlertPublisher\n(assistant notification)"]
    end

    subgraph UI["⑤ UI · Jetpack Compose"]
        WIZ["SetupWizard"]
        HOME["HomeScreen"]
        ACT["ActivityScreen"]
        SET["SettingsScreen"]
    end

    FS -.->|keeps alive| NLS
    BR -.->|restarts| FS
    NLS --> REG
    REG -->|GPay| GA
    REG -->|PhonePe| PA
    GA --> VAL
    PA --> VAL
    VAL -->|valid| DD
    VAL -->|invalid| REJECT["Reject\n(log diagnostic code)"]
    DD -->|unique| ROOM
    DD -->|duplicate| DROP["Drop\n(no announcement)"]
    ROOM --> SQ --> TTS
    ROOM --> AP
    ROOM --> ACT
    DS --> SET
    DS --> HOME

    style FS fill:#ff6b6b,stroke:#333,color:#fff
    style REJECT fill:#666,stroke:#333,color:#fff
    style DROP fill:#666,stroke:#333,color:#fff
```

### 4.3 Component Responsibilities

| Component | Single Responsibility |
|-----------|-----------------------|
| **PaymentNotificationListener** | Receives Android notification callbacks. Extracts only needed fields. Hands off to Registry immediately — does no parsing itself. |
| **ForegroundService** | Keeps the process alive on MIUI. Shows a persistent silent notification. No other logic. |
| **BootReceiver** | Starts ForegroundService after device reboot. One line of work. |
| **PaymentAppRegistry** | Maps package names to adapters. Checks if a package is supported. Returns the right adapter or null. |
| **GooglePayAdapter** | Parses GPay-specific notification text into a normalized `PaymentEvent`. Knows nothing about PhonePe. Returns `Accepted` or `Rejected`. |
| **PhonePeAdapter** | Parses PhonePe-specific notification text into a normalized `PaymentEvent`. Knows nothing about GPay. Returns `Accepted` or `Rejected`. |
| **PaymentEventValidator** | Validates a normalized event: correct type, positive amount, within bounds, INR currency. Rejects uncertain events. |
| **DeduplicationStore** | Checks if an event was already seen (by key hash within 60s, or package+amount within 15s). Persisted in Room. |
| **PaymentEventRepository** | Wraps the Room DAO. Provides coroutine-based insert, 24-hour query, cleanup. Single data access point. |
| **SpeechManager** | Owns the Google TTS engine lifecycle. Initializes, checks language availability, speaks with the right locale, handles errors. |
| **SpeechQueue** | Serializes announcements. Bounded at 10. Switches to batch summary on overflow. Uses `UtteranceProgressListener` for sequencing. |
| **AlertPublisher** | Posts the app's own Android notification after a successful event. Manages notification channels. |
| **SettingsStore** | DataStore wrapper for preferences: language, rate, per-app toggles, mute state, setup-complete flag. |
| **SetupWizard** | First-run guided flow: permissions → MIUI steps → app selection → TTS test → ready. |
| **HomeScreen** | Glanceable status: service running, permission OK, last event, mute toggle. |
| **ActivityScreen** | Rolling 24-hour event list with count and total. |
| **SettingsScreen** | Language picker, speech rate, per-app toggles, privacy info. |

---

## 5. Data Model

### 5.1 PaymentEvent (Room Entity)

```
@Entity(tableName = "payment_events", indices = [Index("receivedAt")])
PaymentEvent {
    id:                 Long        (auto-generated primary key)
    sourcePackage:      String      ("com.google.android.apps.nbu.paisa.user" | "com.phonepe.app")
    receivedAt:         Long        (epoch milliseconds — System.currentTimeMillis())
    amountPaise:        Long        (₹250.50 → 25050 · always integer paise)
    currency:           String      ("INR" — always)
    eventType:          String      ("INCOMING" | "OUTGOING" | "REFUND" | "FAILED" | "PROMO" | "UNKNOWN")
    notificationKeyHash:String      (SHA-256 of sbn.key — for dedup, not raw key)
    transactionRefHash: String?     (SHA-256 of transaction ref if found in extras — nullable)
    announcementStatus: String      ("ANNOUNCED" | "QUEUED" | "FAILED" | "SKIPPED")
    parserVersion:      Int         (adapter version that created this event)
}
```

### 5.2 DeduplicationRecord (Room Entity)

```
@Entity(tableName = "dedup_records")
DeduplicationRecord {
    keyHash:        String      (primary key — SHA-256 of notification key)
    sourcePackage:  String
    amountPaise:    Long
    timestamp:      Long        (epoch millis)
}
```

> Records older than 5 minutes are purged on every dedup check.

### 5.3 SettingsStore (DataStore Preferences)

```
Keys:
    setup_complete:     Boolean     (false until wizard finishes)
    language:           String      ("hi" | "en" | "bn")
    speech_rate:        Float       (0.5 to 2.0, default 1.0)
    gpay_enabled:       Boolean     (default true)
    phonepe_enabled:    Boolean     (default true)
    mute_active:        Boolean     (default false)
    last_event_time:    Long        (epoch millis, for home screen display)
```

### 5.4 Database Rules

- Schema version starts at **1**. Every future field addition gets an explicit `Migration` object — never `fallbackToDestructiveMigration()`.
- 24-hour query: `SELECT * FROM payment_events WHERE receivedAt >= :cutoff AND eventType = 'INCOMING' ORDER BY receivedAt DESC`
- Cleanup: `DELETE FROM payment_events WHERE receivedAt < :cutoff48h` — runs every 6 hours via WorkManager and on every app launch.

---

## 6. Announcement System

### 6.1 Templates

| Language | Locale | Template | Example (₹250) |
|----------|--------|----------|-----------------|
| **Hindi** | `hi_IN` | `"[amount] rupaye praapt hue"` | *"do sau pachaas rupaye praapt hue"* |
| **English** | `en_IN` | `"Received [amount] rupees"` | *"Received two hundred fifty rupees"* |
| **Bengali** | `bn_IN` | `"[amount] taka pawa giyeche"` | *"dui shô pônchash taka pawa giyeche"* |

> Google TTS handles number-to-words conversion for the spoken locale. The template passes the numeric amount and TTS renders it in the language's natural number words.

### 6.2 Speech Behavior

| Rule | Detail |
|------|--------|
| **Audio stream** | `STREAM_ALARM` — plays over DND and silent mode |
| **Audio focus** | Request `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` before speaking. Release on completion. |
| **Wake lock** | Acquire `PARTIAL_WAKE_LOCK` before TTS. Release in `onDone` / `onError`. Tag: `"upivoice:speech"` |
| **Queue** | FIFO, max 10. Items beyond 10 trigger batch: *"[N] payments received. Total [amount] rupaye."* |
| **Sequencing** | Next utterance starts only after `UtteranceProgressListener.onDone()` of the previous one. |
| **Mute mode** | When muted: event is still stored in Room and notification is posted, but TTS is skipped. `announcementStatus = SKIPPED`. |
| **Volume** | Never override user's volume setting. Never force to max. |
| **Test button** | Speaks: *"yah ek pareekshan hai. do sau pachaas rupaye praapt hue"* (Hindi) or equivalent. Notification is clearly labeled "TEST". |

### 6.3 Assistant Notification Format

```
Title:   "Payment notification received"
Body:    "₹250 · PhonePe"
Channel: "payment_alerts" (high importance, default sound)
Action:  Tap → opens ActivityScreen
Auto-cancel: Yes
```

Each event gets a **unique notification ID** (based on `PaymentEvent.id`) so multiple notifications stack rather than overwrite.

---

## 7. MIUI 14 Survival Strategy

> [!CAUTION]
> **Without these steps, MIUI 14 will kill the app within 1–2 hours.** The setup wizard must walk Dad through every one.

### 7.1 Steps Baked Into Setup Wizard

| Step | MIUI Path | Action | Wizard Behavior |
|------|-----------|--------|-----------------|
| 1 | Settings → Apps → Manage apps → UPI Voice → Autostart | **Enable** | Deep-link to app info. Show instruction with screenshot. Verify on return. |
| 2 | Settings → Apps → Manage apps → UPI Voice → Battery saver | **No restrictions** | Same screen. Show instruction. |
| 3 | Settings → Battery & performance → app → Don't optimize | **Don't optimize** | Deep-link to battery optimization list. |
| 4 | Recent apps → long-press → Lock | **Lock** | Show instruction: "Lock the app so you don't accidentally swipe it away." |
| 5 | Settings → Notifications → Notification access | **Enable for UPI Voice** | Deep-link. On Android 13+/HyperOS sideloads, first tap **App info → ⋮ → Allow restricted settings**. Block progress until enabled. |
| 6 | System dialog | **Allow notifications** (POST_NOTIFICATIONS) | Runtime permission request. Explain why. |

### 7.2 Foreground Service Notification

```
Channel:  "service_status" (low importance, NO sound, NO vibration)
Title:    "UPI Voice Assistant"
Body:     "Listening for payments"
Priority: PRIORITY_LOW
Ongoing:  true (cannot be swiped away)
```

This notification's purpose is **only** to keep the process alive. It should be as unobtrusive as possible.

### 7.3 Boot Recovery

- `BootReceiver` listens for `BOOT_COMPLETED`
- On receive → start the `ForegroundService`
- ForegroundService binds the `NotificationListenerService`
- **Note:** On MIUI, `BOOT_COMPLETED` may be delayed until the user unlocks. Payments during locked boot are lost — this is a known Android limitation.

---

## 8. Permissions Manifest

```xml
<!-- Core: receive notifications from other apps -->
<uses-permission android:name="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" />

<!-- Keep the process alive on MIUI/HyperOS (specialUse required on Android 14+) -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />

<!-- Restart after reboot -->
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />

<!-- Show our own notifications (Android 13 runtime) -->
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<!-- Prevent CPU sleep during TTS playback -->
<uses-permission android:name="android.permission.WAKE_LOCK" />
```

**Explicitly NOT included:** `INTERNET`, `READ_SMS`, `RECEIVE_SMS`, `READ_CONTACTS`, `ACCESS_FINE_LOCATION`, `RECORD_AUDIO`, `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`.

---

## 9. Package Structure

```
com.example.upivoice/
│
├── app/
│   ├── MainActivity.kt              — Single-activity Compose host
│   ├── UpiVoiceApplication.kt       — Application class (Room init, DI)
│   └── ForegroundService.kt         — Persistent service for MIUI survival
│
├── notification/
│   ├── PaymentNotificationListener.kt  — NotificationListenerService impl
│   ├── PaymentAppRegistry.kt           — Package → Adapter mapping
│   └── BootReceiver.kt                 — BOOT_COMPLETED handler
│
├── adapters/
│   ├── PaymentNotificationAdapter.kt   — Interface: parse(sbn) → AdapterResult
│   ├── AdapterResult.kt               — Sealed class: Accepted | Rejected
│   ├── GooglePayAdapter.kt            — GPay-specific parser
│   └── PhonePeAdapter.kt              — PhonePe-specific parser
│
├── domain/
│   ├── PaymentEvent.kt                — Room entity + enums
│   ├── PaymentEventValidator.kt       — Validates normalized events
│   └── DeduplicationPolicy.kt         — Multi-layer dedup logic
│
├── data/
│   ├── AppDatabase.kt                 — Room database (version 1)
│   ├── PaymentEventDao.kt             — DAO: insert, query24h, cleanup
│   ├── DeduplicationDao.kt            — DAO: check, insert, cleanup
│   ├── PaymentEventRepository.kt      — Single data access point
│   └── SettingsStore.kt               — DataStore preferences wrapper
│
├── speech/
│   ├── SpeechManager.kt               — TTS lifecycle + language management
│   └── SpeechQueue.kt                 — Bounded queue + batch overflow
│
├── alerts/
│   └── AlertPublisher.kt              — Assistant notification posting
│
└── ui/
    ├── theme/
    │   └── Theme.kt                   — Material 3 theme (large touch targets)
    ├── setup/
    │   └── SetupWizardScreen.kt       — First-run guided flow
    ├── home/
    │   ├── HomeScreen.kt              — Status dashboard + mute toggle
    │   └── HomeViewModel.kt           — Status state management
    ├── activity/
    │   ├── ActivityScreen.kt          — 24-hour rolling event list
    │   └── ActivityViewModel.kt       — Query + aggregation
    └── settings/
        ├── SettingsScreen.kt          — Language, rate, app toggles
        └── SettingsViewModel.kt       — Preferences read/write
```

---

## 10. Milestones

### Overview

```mermaid
flowchart LR
    M1["M1\nAndroid Shell\n(Week 1)"] --> M2["M2\nSpeech Proof\n(Week 1–2)"]
    M2 --> M3["M3\nNotification\nIngress\n(Week 2–3)"]
    M3 --> CAPTURE["⚠️ STOP\nCapture real\nnotifications"]
    CAPTURE --> M4["M4\nFirst Adapter\n(Week 3–4)"]
    M4 --> M5["M5\nSecond Adapter\n(Week 4–5)"]
    M5 --> M6["M6\n24-Hour View\n(Week 5–6)"]
    M6 --> M7["M7\nRelease\nHardening\n(Week 6–7)"]
    M7 --> SHIP["🚀 Install on\nDad's phone"]

    style CAPTURE fill:#ff6b6b,stroke:#333,color:#fff
    style SHIP fill:#6bcb77,stroke:#333
```

---

### M1 — Android Shell · Week 1

**Entry:** Android Studio installed, Redmi connected via USB, ADB works.  
**Exit:** APK installs and shows a Compose home screen on Dad's phone.

| Task | Detail |
|------|--------|
| Create Kotlin project | `minSdk 26`, `targetSdk 37`, `compileSdk 37`, Gradle Kotlin DSL (AGP 9.5.3) |
| Add dependencies | Compose BOM, Material 3, ViewModel, Lifecycle, Room 2.6+, DataStore, WorkManager |
| Create package structure | All folders from §9 with empty placeholder files |
| Build HomeScreen | Single screen: app title + "Setting up…" placeholder |
| Configure signing | Debug keystore (auto) + release keystore (generate and **back up**) |
| **Verify** | Install APK on Redmi → app launches → screen shows |

---

### M2 — Speech Proof · Week 1–2

**Entry:** M1 complete, APK running on device.  
**Exit:** App speaks a test amount in all 3 languages on button press, including with screen off.

| Task | Detail |
|------|--------|
| Build `SpeechManager` | Init TTS, check `isLanguageAvailable()` for `hi_IN`, `en_IN`, `bn_IN`, handle `onInit` |
| Build `SpeechQueue` | FIFO max 10, `UtteranceProgressListener` sequencing, batch overflow logic |
| Implement templates | Hindi/English/Bengali phrases with amount substitution |
| Wire to UI | "Test Voice" button on HomeScreen, language picker, TTS status indicator |
| Handle wake lock | Acquire `PARTIAL_WAKE_LOCK` before speak, release in `onDone`/`onError` |
| Handle audio focus | `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` on `STREAM_ALARM` |
| **Verify** | Press button → phone speaks clearly. Test: screen off, with Bluetooth, with earphones |
| **Bengali decision** | If Bengali TTS is garbled or unavailable → mark as "not supported on this device", default Hindi |

---

### M3 — Notification Ingress · Week 2–3

**Entry:** M2 complete, speech works.  
**Exit:** App receives and logs GPay/PhonePe notifications (no parsing yet).

| Task | Detail |
|------|--------|
| Build `PaymentNotificationListener` | `onNotificationPosted`: extract package, key, title, text, extras. `onNotificationRemoved`: log. `onListenerConnected/Disconnected`: update state. |
| Build `PaymentAppRegistry` | Map: `com.google.android.apps.nbu.paisa.user` → GPay, `com.phonepe.app` → PhonePe. `isSupported()` filter. |
| Build `ForegroundService` | Persistent "Listening for payments" notification. `service_status` channel (low, silent). `foregroundServiceType="specialUse"` for Android 14+. Start on app launch. |
| Build `BootReceiver` | On `BOOT_COMPLETED` → start ForegroundService. |
| Implement permission flow | Check `getEnabledListenerPackages()`. Deep-link to notification access (plus Android 13+ Restricted Settings guidance). Request `POST_NOTIFICATIONS`. Show status on HomeScreen. |
| Update AndroidManifest | All services (`specialUse` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`), receiver, permissions, intent filters |
| **Verify** | Pay yourself ₹1 on GPay → app logs the notification title+text. Same with PhonePe. |

> [!WARNING]
> **HARD STOP after M3.** Before M4, you MUST capture real notification data from 3–5 test payments per app. Record every field listed in §10.1 below. This data drives the adapters.

#### 10.1 Notification Capture Checklist

For each test payment, record:

```
□ sbn.packageName
□ sbn.key
□ sbn.groupKey
□ sbn.isGroup (boolean)
□ notification.extras.getString("android.title")
□ notification.extras.getString("android.text")
□ notification.extras.getCharSequence("android.bigText")
□ notification.extras.getString("android.subText")
□ notification.extras.getString("android.infoText")
□ notification.category
□ All other extras keys and their types/values
```

Capture for:
- ✅ Incoming payment (₹1, ₹10, ₹100 — different amounts)
- ❌ Outgoing payment (you pay someone)
- ❌ Failed/declined payment (if you can trigger one)
- ❌ Promotional notification from GPay/PhonePe (wait for one or find in history)

---

### M4 — First Adapter · Week 3–4

**Entry:** M3 complete + real notification captures in hand.  
**Exit:** One payment app is fully parsed and announced end-to-end.

Pick whichever app had the **clearest, most parseable notification text**.

| Task | Detail |
|------|--------|
| Build `PaymentEvent` entity | All fields from §5.1, Room annotations, indices |
| Build `DeduplicationRecord` entity | Fields from §5.2 |
| Build `AppDatabase` | Version 1, both DAOs, explicit schema |
| Build `PaymentNotificationAdapter` interface | `parse(sbn): AdapterResult` → `Accepted(PaymentEvent)` or `Rejected(reason)` |
| Build first adapter (GPay or PhonePe) | Regex patterns from captured notifications. Classify incoming/outgoing. Extract amount. Handle Indian number format `1,00,000`. |
| Build `PaymentEventValidator` | Type = INCOMING, amount > 0 and ≤ 10,00,000 × 100 paise, currency = INR |
| Build `DeduplicationPolicy` | Layer 1: same keyHash within 60s. Layer 2: same package+amount within 15s. Purge records > 5 min. |
| Build `PaymentEventRepository` | Wraps DAO. Coroutine insert, 24h query, cleanup. |
| Build `AlertPublisher` | `payment_alerts` channel (high importance). Format: "Payment notification received · ₹250 · PhonePe". Unique IDs. Auto-cancel. |
| Wire the full pipeline | Listener → Registry → Adapter → Validator → Dedup → Repository → Speech + Notification |
| Write unit tests | Fixtures from real captures. Test: incoming ✅, outgoing ❌, promo ❌, malformed ❌, duplicate ❌, two distinct same-amount ✅✅ |
| **Verify** | Real ₹1 payment → Redmi speaks *"ek rupaya praapt hua"* → notification appears |

---

### M5 — Second Adapter · Week 4–5

**Entry:** M4 complete, first app works end-to-end.  
**Exit:** Both GPay and PhonePe are parsed and announced.

| Task | Detail |
|------|--------|
| Build second adapter | Parse based on that app's captured notifications. Independent regex and classification. |
| Handle notification groups | Detect `isGroup` / summary notifications. Extract children via `getActiveNotifications()`. Process children, skip summaries. |
| Add per-app toggles | DataStore flags + Settings screen switches |
| Add adapter versioning | Each adapter has a `VERSION` constant stored in `PaymentEvent.parserVersion` |
| Write unit tests | Full fixture suite for the second app |
| **Verify** | Test ₹1 from both apps → both correctly parsed → both announced → both show in logs |

> [!CAUTION]
> If the second app doesn't expose a parseable amount in its notifications, **mark it as "not supported"** in the app. Do not guess.

---

### M6 — 24-Hour Activity View · Week 5–6

**Entry:** M5 complete, both apps work.  
**Exit:** Activity screen shows rolling 24-hour history with totals.

| Task | Detail |
|------|--------|
| Build `ActivityScreen` | Header: "Notifications announced in last 24 hours". Summary card: count + total. Event list: time, app icon, amount. Empty state. Pull-to-refresh. |
| Build `ActivityViewModel` | Observe `Flow<List<PaymentEvent>>` from repository. Compute count + sum. Auto-refresh via Room invalidation. |
| Implement data cleanup | On launch: delete events > 48h. WorkManager: repeat every 6h. Never delete within 24h window. |
| Navigation | HomeScreen → ActivityScreen (button/card). Notification tap → ActivityScreen. |
| **Verify** | Multiple payments from both apps → list correct, totals accurate, events auto-disappear after 24h |

---

### M7 — Release Hardening · Week 6–7

**Entry:** M6 complete, core features work.  
**Exit:** Production APK installed on Dad's phone, survives a full workday.

| Task | Detail |
|------|--------|
| Build `SetupWizard` | 10-step guided flow from §7.1. Deep links, instructions, verification at each step. `setup_complete` flag in DataStore. |
| Polish HomeScreen | Big mute toggle. Overall status badge. Per-app readiness indicators. Last event time. Service status. Large, high-contrast controls. |
| Build SettingsScreen | Language picker (Hindi/English/Bengali). Speech rate slider. Per-app toggles. Privacy explainer: "This app reads GPay and PhonePe notifications to announce payments. No data leaves this phone." |
| Error recovery | Listener disconnected → banner + "Tap to fix". TTS unavailable → banner + link. Permission revoked → banner + deep link. |
| Security audit | No raw notification text in DB ✓. No INTERNET ✓. No personal details in release logs ✓. R8/ProGuard enabled ✓. |
| Generate release APK | Signed with release keystore. Back up keystore to PC. |
| Run device test matrix | All 12 scenarios from §11 |
| Install on Dad's phone | Walk him through setup wizard in person. Watch first real payment go through. |
| **Verify** | App survives a full day at the shop without manual intervention |

---

## 11. Device Test Matrix

Run every scenario on Dad's Redmi Note 10 Pro Max before declaring done.

| # | Scenario | Expected Result | Pass? |
|---|----------|-----------------|-------|
| 1 | Screen on, app open | Speaks + notification | ☐ |
| 2 | Screen on, app in background | Speaks + notification | ☐ |
| 3 | Screen off | Speaks + notification | ☐ |
| 4 | After device reboot | Auto-starts, speaks on next payment | ☐ |
| 5 | After 8 hours idle (overnight) | Still announces next morning | ☐ |
| 6 | With earphones/headphones plugged in | Speaks through earphones | ☐ |
| 7 | With Bluetooth speaker connected | Speaks through Bluetooth | ☐ |
| 8 | Phone in DND mode | Still speaks (STREAM_ALARM) | ☐ |
| 9 | Phone on vibrate/silent | Still speaks (STREAM_ALARM) | ☐ |
| 10 | Burst: 5 payments in 30 seconds | All 5 announced in order, no overlap | ☐ |
| 11 | Phone with MIUI battery saver ON | Still announces | ☐ |
| 12 | App update (install new APK over old) | History preserved, no crash | ☐ |

---

## 12. Risk Register

| Risk | Chance | Impact | Mitigation | Owner |
|------|--------|--------|------------|-------|
| MIUI kills background service | 🔴 High | No announcements | Foreground service + autostart + battery whitelist + lock in recents | Setup wizard (M7) |
| GPay changes notification format | 🟡 Medium | GPay adapter breaks | Adapter versioning + "not validated" status + parse failure count alert | Adapter (M4/M5) |
| PhonePe changes notification format | 🟡 Medium | PhonePe adapter breaks | Same as above | Adapter (M4/M5) |
| Bengali TTS quality is poor | 🟡 Medium | Bengali unusable | Test in M2. If poor → disable, default Hindi. | Speech (M2) |
| TTS voice pack not downloaded | 🟡 Medium | No speech at all | Setup wizard checks + guides to Google TTS settings | Setup wizard (M7) |
| Dad swipe-kills the app | 🟡 Medium | Stops working until reopened | Lock in recents + persistent notification + "app not running" alert | Setup wizard (M7) |
| Duplicate payments announced twice | 🟢 Low | Confusion | Multi-layer dedup: key 60s + package+amount 15s, never amount-only | Dedup (M4) |
| Customer fakes a payment notification | 🟡 Medium | False positive | App label: "notification announced" not "verified". Dad checks bank app for large amounts. | UI copy (M7) |
| Notification access revoked by MIUI update | 🟢 Low | Complete failure | Periodic permission check + user alert on HomeScreen | Health check (M3) |
| Room migration fails on app update | 🟢 Low | History lost | Explicit `Migration` objects from version 1. Never destructive. | Database (M4) |

---

## 13. Glossary

| Term | Meaning in This Project |
|------|-------------------------|
| **Payment notification** | A notification posted by GPay/PhonePe to Android. NOT proof of bank credit. |
| **Assistant notification** | A notification created by **our app** after accepting a payment event. |
| **Adapter** | A parser for one specific payment app's notification format. Each app has its own. |
| **PaymentEvent** | The normalized internal record after a notification is parsed and validated. |
| **Rolling 24-hour window** | Events from `now - 24 hours` to `now`. Not a calendar day. |
| **Deduplication** | Preventing the same payment from being announced twice. Uses notification key + time window. |
| **Foreground service** | An Android service with a visible notification that tells the OS "don't kill this process." |
| **STREAM_ALARM** | The Android audio channel used for alarms. Plays even in DND and silent mode. |

---

## 14. Naming Conventions

| Item | Convention | Example |
|------|-----------|---------|
| Kotlin files | PascalCase | `GooglePayAdapter.kt` |
| Functions | camelCase | `parseNotification()` |
| Room tables | snake_case | `payment_events` |
| DataStore keys | snake_case | `speech_rate` |
| Notification channels | snake_case ID, human name | ID: `payment_alerts`, Name: "Payment Alerts" |
| Package | lowercase dot-separated | `com.example.upivoice.adapters` |
| Test files | Same name + `Test` suffix | `GooglePayAdapterTest.kt` |
| Branches | `m[N]/description` | `m1/android-shell`, `m4/gpay-adapter` |

---

> [!IMPORTANT]
> **Next action:** Install "Notification History Log" on the Redmi. Make ₹1 test payments on GPay and PhonePe. Share the captured notification data. Then we start M1.

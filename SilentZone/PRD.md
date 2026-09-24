# SilentZone (working title)
### Product Requirements Document — v1
**Owner:** Gail
**Scope:** Personal-use Android app, portfolio/interview showcase project
**Last updated:** September 18, 2026

---

## 1. Problem Statement

### 1.1 Problem 1 — Unwanted sound in quiet zones
The user has personally experienced and witnessed embarrassing disruptions caused by a phone ringing in a place where it should have been silent — e.g. during a church mass, and during a movie in a theater. Manually remembering to silence the phone every time is unreliable. Most Android users already keep device location turned on (partly for anti-theft tracking), so location can be used as a passive, automatic trigger without requiring new user behavior.

### 1.2 Problem 2 — Missed transit stops
When traveling by bus or train, the user has fallen asleep or lost track of time and missed their intended stop. A generic timer doesn't help because travel time is variable (traffic, delays). A location-aware alarm that fires based on proximity to the destination, not elapsed time, solves this more reliably.

### 1.3 Non-goals for v1
- No user authentication / accounts (single local user, no login flow)
- No polished UI/UX — functional dashboard only
- Not built for production scale or multiple users
- No feature exploration beyond the two core features below

---

## 2. Core Features

### 2.1 Feature A — Auto-Silent Zones (geofenced silence automation)
- User defines one or more "silence zones": a location (lat/long) plus a radius (minimum ~100–150m — see §4.2).
- If the device remains inside a zone continuously for a configurable **dwell period** (default 5–10 min, adjustable), the app switches the ringer to Silent/Vibrate.
- On exiting the zone, the app reverts to whatever sound profile was active immediately before entry.
- The dwell requirement (not instant on-entry) filters out false positives from just walking past a zone.
- Manual override/cancel available from the dashboard.

### 2.2 Feature B — Location-Based Travel Alarm
- User sets a destination point plus a trigger radius (e.g. ~500m, adjustable).
- On entering that radius, the app fires a **vibration-based** alert.
- One-shot per trip — once triggered, it must be manually reset before it can fire again, to avoid alert spam while lingering nearby.
- Multiple saved destinations allowed; only one "armed" per trip.

### 2.3 Feature C — Dashboard (minimal, functional only)
- Single-screen home view showing:
  - List of Silence Zones (name, radius, active/inactive, current silence state)
  - List of Travel Alarms (name, radius, armed/disarmed toggle)
  - Quick-add button for a new zone or alarm
- No onboarding, no auth screens, no visual polish — functionality over form.

---

## 3. Permissions and System Access

| Permission | Why it's needed |
|---|---|
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Required for geofencing |
| `ACCESS_BACKGROUND_LOCATION` | Keeps geofences monitored when app isn't foregrounded (separate runtime request on Android 10+) |
| `ACCESS_NOTIFICATION_POLICY` | Needed to touch DND/interruption filter state — granted via a system settings screen, not a runtime prompt |
| `POST_NOTIFICATIONS` (Android 13+) | Needed to show alert notifications for Feature B |
| `RECEIVE_BOOT_COMPLETED` | Re-registers geofences after reboot (registrations don't survive a restart) |

**Important platform constraint:** on Android 15 (API 35) and above, apps can no longer directly flip the device's global DND state. Instead, they must contribute an `AutomaticZenRule`, which the system merges into the overall policy using a most-restrictive-wins approach. **Design decision:** implement Feature A primarily via direct `AudioManager` ringer-mode changes (SILENT/VIBRATE) rather than relying on system-wide DND, so it keeps working reliably across OS versions.

**Request flow:** request permissions progressively, only when the action needs them — not all at once on first launch. Each permission gate does a simple check → request/deep-link → block only that feature until granted.

---

## 4. Background Execution and Battery Strategy

### 4.1 Core decision
Use `GeofencingClient` (Google Play Services) rather than a custom foreground service that polls GPS and computes distance manually. The OS offloads and batches this monitoring, which is far more battery-efficient.

### 4.2 Radius guidance
Minimum ~100m radius for silence zones (tighter radii are unreliable given typical Wi-Fi/network location accuracy, and cost more battery to resolve). Travel alarms can use a larger radius (300–500m+), which fits the "wake up before your stop" use case anyway.

### 4.3 Transition types
- **Feature A:** use the **DWELL** transition type with the loiter delay set to the configured dwell period — this maps directly onto the "stay for 5–10 min" requirement without custom timer logic.
- **Feature B:** use the **ENTER** transition type on the destination radius.

### 4.4 Efficient callback handling
Keep the geofence `BroadcastReceiver` itself lightweight (the system throttles/kills long-running background work). Hand off actual state changes (ringer mode, notifications) to a small service call, and persist zone/alarm state to a local database (Room) so state survives app kills.

### 4.5 Reboot resilience
A `BOOT_COMPLETED` receiver reloads saved zones/alarms and re-registers all geofences. Without this, automation silently stops after every reboot.

### 4.6 Power priority
Where a plain location fix is unavoidable (e.g. "use current location" when creating a zone), use `PRIORITY_NO_POWER` or `PRIORITY_BALANCED_POWER_ACCURACY` rather than continuous high-accuracy GPS.

---

## 5. High-Level Technical Architecture

**Stack:**
- Kotlin
- Google Play Services Location library (`GeofencingClient`, `FusedLocationProviderClient`)
- Room database for local persistence
- `BroadcastReceiver` for geofence transitions, `WorkManager` for deferrable background work
- `AudioManager` for ringer control (primary), `AutomaticZenRule` as a secondary/optional DND integration

**Data model (conceptual, no auth needed):**
- `SilenceZone`: id, name, latitude, longitude, radius, dwellMinutes, isActive, currentlySilenced, priorRingerMode
- `TravelAlarm`: id, name, latitude, longitude, radius, isArmed, hasTriggeredThisTrip

**Explicitly deferred:** accounts/auth, cloud sync, polished UI/theming, any feature beyond A and B.

---

## 6. AI Coding Agent Workflow — "Loop Engineering" Strategy

Because this project will be built with the help of an AI coding agent across multiple sessions, the agent's usable context window will not span the whole project. The fix is to externalize project memory into a small set of living files inside the repo that the agent reads at the start of every session and updates at the end of every work loop, rather than relying on the conversation history alone.

### 6.1 The three memory files

**`TASKS.md`** — the backlog and the current focus
- A checklist of discrete, scoped tasks (e.g. "Implement GeofencingClient setup", "Add Room entities for SilenceZone")
- One task marked clearly as **`CURRENT`** at any time — the single thing the agent should be working on right now
- Tasks broken small enough that one can usually be completed within a single agent session
- New tasks discovered mid-work get appended here, not solved as unplanned detours

**`PROGRESS.md`** — the append-only work log
- Every session ends with a short dated entry: what was completed, what decisions were made and why, what broke and how it was fixed
- Never edited retroactively — it's a history, not a status page
- This is what lets the agent (or Gail) reconstruct *why* the code looks the way it does, months later

**`STATE.md`** — the current snapshot
- A living (overwritten, not appended) summary of: current repo structure, key files and what they do, which permissions/dependencies are wired up so far, what's known to be working vs. stubbed
- This is the fastest way for an agent to "re-orient" without re-reading the whole codebase every session

### 6.2 The loop
At the start of each work session, the agent reads all three files in order: `STATE.md` (where things stand) → `TASKS.md` (what's next) → the latest few entries of `PROGRESS.md` (recent history/context). It then works on the `CURRENT` task only. Before ending the session, it: (1) updates `STATE.md` if the repo structure or architecture changed, (2) appends a dated entry to `PROGRESS.md`, and (3) updates `TASKS.md` — marking the completed task done, promoting the next task to `CURRENT`, and adding any newly discovered tasks.

### 6.3 Why this matters here specifically
This project has several stateful, easy-to-forget details — permission request ordering, the DND-vs-AudioManager decision, the dwell-vs-enter transition split, reboot re-registration — that are exactly the kind of thing an agent re-deriving context from scratch each session tends to silently drop or contradict. Keeping them written down in `STATE.md` and `PROGRESS.md` (rather than only in this PRD) means each new session starts from the same shared understanding instead of drifting.

### 6.4 Suggested repo layout
```
/SilentZone
  /app            (source)
  TASKS.md
  PROGRESS.md
  STATE.md
  PRD.md          (this document — the stable reference, rarely edited)
```

---

## 7. Open Questions / Deferred for Later
- Should silence zones support a schedule (e.g. only active during mass times) rather than always-on? — deferred.
- Should travel alarms auto-disarm after triggering, or require manual re-arm? — **decision: require manual re-arm**, to keep v1 logic simple.
- Samsung/Xiaomi and other OEMs apply extra background-restriction layers beyond stock Android that can kill background location more aggressively — noted as a known limitation, not solved for in v1.

---

## 8. Success Criteria for v1
- Both features work reliably in daily use without needing the app open in the foreground.
- Battery impact is unnoticeable relative to normal location-services use.
- Automation survives a device reboot with no manual re-setup.
- The project is demonstrable in an interview: the candidate can walk through the geofencing/dwell logic, the permission model, the battery-conscious architecture, and the agent workflow used to build it, as deliberate engineering decisions.

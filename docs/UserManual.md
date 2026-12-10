# Dosezy User Manual

Welcome to **Dosezy**! Dosezy is your personal, accessible, and 100% private companion for managing daily medications, setting critical reminders, tracking pill inventory, monitoring adherence, and keeping your whole family healthy.

This guide provides a complete, step-by-step walkthrough of all features in Dosezy in clear, everyday language.

---

## 📋 Table of Contents

1. [App Overview, 12 Languages & Dark/Light Themes](#1-app-overview-12-languages--darklight-themes)
2. [Home Dashboard, Live Status Badges & Intake Undo](#2-home-dashboard-live-status-badges--intake-undo)
3. [Clinical Dose Skipping & Mandatory Reason Logging](#3-clinical-dose-skipping--mandatory-reason-logging)
4. [Daily Completion Banner & Full Schedule Review](#4-daily-completion-banner--full-schedule-review)
5. [Adding, Editing, Searching & Archiving Medications](#5-adding-editing-searching--archiving-medications)
   - [Live Medication Search & Instant Feedback](#live-medication-search--instant-feedback)
   - [Medicine Photos & Food Instructions](#medicine-photos--food-instructions)
   - [Dosage Units & Frequency Patterns](#dosage-units--frequency-patterns)
   - [Multi-Dose Quick Presets (1x, 2x, 3x, 4x)](#multi-dose-quick-presets-1x-2x-3x-4x)
   - [12-First Grid Time Picker](#12-first-grid-time-picker)
   - [Sorting & Custom Reordering](#sorting--custom-reordering)
   - [Discontinuing & Archiving Medications](#discontinuing--archiving-medications)
   - [Form Validation Feedback & Confirmation](#form-validation-feedback--confirmation)
6. [Critical Full-Screen Alarms, Volume Rocker Silence & Custom Tones](#6-critical-full-screen-alarms-volume-rocker-silence--custom-tones)
   - [Grouped Alarms & "Take All"](#grouped-alarms--take-all)
   - [Hardware Volume Rocker Silence](#hardware-volume-rocker-silence)
   - [Back-Gesture Snooze](#back-gesture-snooze)
   - [Persistent Nagging Alarms](#persistent-nagging-alarms)
   - [ADHD & Distraction Intake Safeguard](#adhd--distraction-intake-safeguard)
   - [On-the-Fly Custom Snooze Options](#on-the-fly-custom-snooze-options)
   - [Customizable Alarm Duration & Audio Volume](#customizable-alarm-duration--audio-volume)
   - [Custom Ringtone Selection](#custom-ringtone-selection)
   - [Dynamic Snooze Presets](#dynamic-snooze-presets)
7. [Notification Reliability Shield & Diagnostics](#7-notification-reliability-shield--diagnostics)
8. [Pill Inventory, Automatic Refill Warnings & Pharmacy Refill Orders](#8-pill-inventory-automatic-refill-warnings--pharmacy-refill-orders)
9. [Interactive Schedule Calendar & TalkBack Accessibility](#9-interactive-schedule-calendar--talkback-accessibility)
10. [Adherence Analytics & Multi-Ring Scores](#10-adherence-analytics--multi-ring-scores)
11. [Structured Preferences & Dose Tracking Settings](#11-structured-preferences--dose-tracking-settings)
12. [International Emergency Dialing & Profile Contacts](#12-international-emergency-dialing--profile-contacts)
13. [Managing Multiple Family Profiles & Deletion Safeguards](#13-managing-multiple-family-profiles--deletion-safeguards)
14. [Full ZIP Backup, Selective Restore & Conflict Resolution](#14-full-zip-backup-selective-restore--conflict-resolution)
15. [Doctor PDF Reports & CSV Adherence Logs](#15-doctor-pdf-reports--csv-adherence-logs)
16. [Home Screen Widget & Profile Binding](#16-home-screen-widget--profile-binding)
17. [Help, Support, About Dosezy & Updates](#17-help-support-about-dosezy--updates)

---

## 1. App Overview, 12 Languages & Dark/Light Themes

Dosezy is built with accessibility and visual clarity as foundational principles: high-contrast color palettes, large typography, direct navigation, and zero confusing multi-tier submenus.

### 12 Supported World Languages:
Dosezy is fully translated across all screens, notification actions, alarms, and settings in **12 native languages**:
- 🇬🇧 English
- 🇪🇸 Spanish (Español)
- 🇮🇳 Hindi (हिन्दी)
- 🇨🇳 Chinese (中文)
- 🇵🇹 Portuguese (Português)
- 🇸🇦 Arabic (العربية)
- 🇫🇷 French (Français)
- 🇩🇪 German (Deutsch)
- 🇯🇵 Japanese (日本語)
- 🇷🇺 Russian (Русский)
- 🇮🇹 Italian (Italiano)
- 🇧🇩 Bengali (বাংলা)

### Changing Language, Theme, or Time Format:
1. Tap the **Menu** tab at the bottom right.
2. Tap **Preferences**.
3. Under **General**:
   - **Language**: Choose from 12 supported languages (or System Default).
   - **Time Format**: Choose **System Default**, **12-Hour (AM/PM)**, or **24-Hour**.
4. Under **Appearance**:
   - **Theme**: Choose between **System Default**, **Light Mode**, or sleek **Dark Mode**.
   - **Timeline View**: Toggle the vertical progress timeline mode on the Home screen.
   - **Strong Borders**: Show crisp high-contrast borders around cards, input fields, buttons, and scheduled calendar days for easier visibility.
   - **Hide Navigation Add Button**: Symmetrically distribute bottom navigation tabs and place the Add button directly on the Medicines screen.
   - **Collapsible Time Slots**: Allow expanding and collapsing time groups when Timeline View is enabled.

---

## 2. Home Dashboard, Live Status Badges & Intake Undo

The **Home** screen displays your daily schedule in two clean visual layouts that you can switch between instantly:
- **Standard Card View**: Doses grouped by chronological time headers (`08:00 AM`, `01:00 PM`, etc.) with countdown badges.
- **Timeline Mode**: An expanded vertical timeline view displaying the day's medications along a continuous progress line with color-coded status nodes (green for taken, amber for late, red for missed, blue for pending). Tap the timeline icon in the top app bar or toggle it in **Menu > Preferences > Appearance**.

### Time Section Headers (Standard View):
Below each time header, Dosezy displays real-time countdown badges:
- `To be taken in 45m`: An upcoming dose.
- `1h 15m ago`: A dose whose time has passed.
- `All medications taken`: All pills in this time slot are logged.

### Medication Card Badges & Actions:
Each medicine card displays its pill visual, name, dosage, meal instructions, stock warning, and direct action buttons:
- 🟢 **Taken**: Green button displaying the recorded completion timestamp (e.g., `Taken at 08:05 AM`).
- ⚪ **Take**: Primary action button for due or upcoming medications.
- 🟧 **Mark Late**: Appears when a dose is past due but within your configured late window.
- 🔴 **Missed**: Indicates a dose that passed your missed window.
- 📝 **Skipped**: Displays directly inside the Skipped button along with the recorded explanation underneath (e.g., `Doctor advised pause`).

### Configurable Dose Undo with Safety Confirmation:
To prevent accidental reversals, Dosezy includes an optional Dose Undo safety setting:
1. Enable **Allow Dose Undo** under **Menu > Preferences > Dose Tracking** (disabled by default to protect your stock counts and compliance logs).
2. When enabled, if you mark a dose as Taken or Late, a 5-second snackbar appears at the bottom with an **"Undo"** option, and tapping the **Taken** / **Skipped** status button lets you undo cleanly.
3. Tapping Undo displays a confirmation dialog asking you to confirm the reversal. Once confirmed, Dosezy resets the dose status back to **Pending** and safely returns any deducted tablet counts to your inventory.
4. When disabled, recorded doses remain safely locked to prevent inadvertent taps.

### Per-Dose Notes, Action Menu & Meal Logging:
Track how your medications affect you or record meal conditions at intake:
1. Enable **Dose Notes** in **Menu > Preferences > Dose Tracking**. When turned off, notes stay hidden for a clean, clutter-free Home screen.
2. When you tap a recorded **Taken** or **Skipped** status button on either **Home** or **Schedule**, Dosezy opens a clean dose action sheet if both **Dose Notes** and **Allow Dose Undo** (or **Edit Time / Skip**) are active, or opens the active option directly when only one is turned on.
3. You can also toggle **Prompt on Dose Taken** to automatically open the note prompt whenever a dose is marked as Taken or Late.
4. Tap quick suggestion tags (such as *"With food"*, *"Empty stomach"*, *"Before meal"*, *"After meal"*, *"Mild nausea"*, *"Headache"*, *"Dizziness"*) or type custom symptoms and notes.
5. Tap **Save Note** to log the note with your dose, or tap **Skip** if you do not need to add notes.
6. Recorded notes appear neatly in compact chips on the dose card and inside your schedule calendar. Tap any card action or note to update it anytime.

### Manually Record Dose Time:
If you took a medication earlier but forgot to mark it on time, you can record the exact past time you took the dose:
1. When logging a dose, select or enter the exact time the medication was consumed.
2. If note logging is enabled, you can also attach intake notes directly within the time picker dialog.
3. Dosezy logs your specified intake time rather than just the current moment, ensuring your adherence timeline and medical compliance history remain strictly accurate.

### Crossing Time Zones (Doses Shift With You):
When traveling across time zones:
- Dosezy automatically keeps your scheduled medication routine anchored to your daily local routine without time distortion.
- Reminders shift seamlessly with your active timezone so you never have to manually recalibrate schedules while traveling.

---

## 3. Clinical Dose Skipping & Mandatory Reason Logging

Patients occasionally need to pause medications due to adverse reactions, doctor instructions, fasting, or illness. Dosezy provides a medically sound dose skipping workflow that protects both clinical safety and adherence records.

### Enabling Dose Skipping:
1. Tap **Menu > Preferences**.
2. Scroll to the **Dose Tracking** section.
3. Switch on **Allow Dose Skipping**.

### Skipping a Dose:
1. On your Home screen dose cards or on full-screen alarm alerts, an outlined **"Skip"** button will appear.
2. Tapping Skip opens the **Clinical Skip Reason** dialog.
3. Select from 6 standardized clinical reasons:
   - 🩺 **Doctor advised pause**: Temporary suspension recommended by your physician.
   - ⚠️ **Side effects / adverse reaction**: Experiencing intolerance, allergy, or adverse symptoms.
   - 🍽️ **Fasting / medical procedure**: Required to fast before lab tests or clinical procedures.
   - 🤢 **Nausea / vomiting / illness**: Acute sickness preventing oral intake.
   - 📦 **Ran out of medicine**: Awaiting pharmacy refills.
   - 💬 **Other reason**: Freeform clinical notes.
4. Tap **Confirm Skip**. The card shows **Skipped** with your selected reason clearly underneath.
5. **Adherence Protection**: Clinically skipped doses are intentionally excluded from missed penalties in your Analytics compliance score.
6. **Reversible Undo**: Tap the **Skipped** button (with Allow Dose Undo enabled) to reverse a skip back to Pending.

---

## 4. Daily Completion Banner & Full Schedule Review

When all medications scheduled for today are logged:
- A cheerful **All Good** completion banner is displayed at the top of the Home screen.
- Crucially, **today's full medication list remains visible underneath** in a clean, checked review state.
- Patients and caregivers can inspect exact dosages, meal notes, and timestamps throughout the day, or tap Undo if any entry was logged by mistake.

---

## 5. Adding, Editing, Searching & Archiving Medications

### Adding a Medication:
1. Tap **Medicines** in the bottom navigation bar.
2. Tap **"+ Add Medicine"** (or the **"Add Your First Medication"** button on an empty list).
3. Enter the **Medicine Name** (e.g., *Metformin*, *Atorvastatin*, *Lisinopril*).

### Offline Medicine Name Suggestions (US Medicines):
As you type at least two letters of a medicine name, Dosezy shows **Matching medicines** from a built-in list of over 20,800 US prescription and over-the-counter medicines. You can search by brand name (e.g., *Tylenol*), generic name (e.g., *acetaminophen*) or active ingredient. Each medicine appears once, with its generic name, forms and a preview of its strengths.

Tapping a suggestion fills in the medicine name. The **Dosage** card then shows that medicine's **Available strengths** (with the form, such as tablet or liquid, when it comes in more than one). Tapping a strength:
- Fills in the dose and unit for simple strengths (e.g., *10 mg*, *50 mcg*, *20 mEq*). Change the amount if you take more than one tablet or capsule at a time.
- For liquids (e.g., *160 mg/5 mL*) and combination medicines, picks the matching unit (mL, tablet, etc.) but leaves the amount for you to enter from your prescription.
- Adds the generic name, strength and form to **Notes**, but only if Notes is empty or still holds a note Dosezy added.

If a medicine is sold in only one strength, it is chosen automatically. The list is built into the app and searched entirely on your phone, so nothing you type is sent anywhere. It comes from the U.S. FDA's public-domain NDC Directory and is refreshed with app updates. Medicines sold only outside the US may not appear; you can always type any name yourself.

### Live Medication Search & Instant Feedback:
At the top of the **Medicines** screen, an instant search bar filters your active roster in real time by medicine name or doctor notes, and searches inside **Discontinued Medications** when expanded. If no medications match your query, Dosezy presents an encouraging empty state with a 1-tap **"Clear search"** button.

### Medicine Photos & Food Instructions:
- **Medicine Photo**: Tap the camera icon to photograph your pill box or choose an image from your gallery with built-in cropping.
- **Meal Instructions**: Choose between:
  - 🍽️ *Before Food*
  - 🍲 *With Food*
  - 🥗 *After Food*
  - ⏱️ *No Food Instructions*

### Dosage Units & Frequency Patterns:
- **Dosage**: Enter the quantity (supports whole or fractional amounts like `0.5` or `1.5`, plus optional different dosages per time slot) and select the unit:
  - `tablet`, `capsule`, `mg`, `mcg`, `mEq`, `mL`, `drop`, `puff`, `ampule`, `spray`, `sachet`, or `scoop`.
- **Pill Shape Icons**: Choose from 10 distinct medication visuals: Round, Capsule, Oval, Liquid, Inhaler, Injection, Drops, Patch, Spray, and Sachet.
- **Frequency Pattern**:
  - **Daily**: Every day.
  - **Weekly**: Choose specific days of the week (e.g., Mon, Wed, Fri).
  - **Monthly**: Choose specific calendar dates (e.g., 1st, 15th).
  - **Every X Hours** / **Every X Days** / **Every X Weeks (Custom)**: Flexible spacing tailored to your prescription.
  - **Cyclical**: Active days followed by pause days (e.g., 21 days on, 7 days off).
  - **As Needed (PRN)**: For rescue or symptom medications taken when needed, with optional minimum safe interval eligibility alerts.
  - **Rolling Intake Intervals**: Optional dynamic scheduling where taking a dose shifts the next due dose automatically from your actual intake time (`taken time + interval`) to maintain safe spacing.

### Multi-Dose Quick Presets (1x, 2x, 3x, 4x):
Populate standard time intervals with a single tap:
- **1x Daily**: `08:00 AM`
- **2x Daily**: `08:00 AM`, `08:00 PM`
- **3x Daily**: `08:00 AM`, `02:00 PM`, `08:00 PM`
- **4x Daily**: `08:00 AM`, `12:00 PM`, `04:00 PM`, `08:00 PM`

### 12-First Grid Time Picker:
Tap any dose time chip to open the intuitive time picker:
- **12 is at the top**: Hour numbers start with 12 followed by 1 to 11 for natural morning/night selection.
- **AM / PM Toggle**: 1-tap switching.
- **Quick Minute Chips**: Tap `:00`, `:15`, `:30`, or `:45`, or slide the minute bar for exact minute precision.

### Sorting & Custom Reordering:
Keep your medicines organized just the way you like:
1. On the **Medicines** screen, tap the **Sort** button next to search.
2. Choose from 5 sorting options:
   - **Default**: Order medicines were added.
   - **Name (A-Z)**: Alphabetical from A to Z.
   - **Name (Z-A)**: Alphabetical from Z to A.
   - **Scheduled Time**: Ordered by earliest scheduled dose of the day.
   - **Custom Reorder**: Manually arrange medications into your personal preferred order using simple up and down arrows.

### Discontinuing & Archiving Medications:
When a treatment course finishes:
1. Open the medication from the Medicines screen and tap **Edit**.
2. Tap **Discontinue / Archive**.
3. The medicine moves to your **Discontinued Medications** section at the bottom of the Medicines screen. It is neatly organized within an expandable and collapsible accordion so active medications remain clutter-free. Its past calendar logs, historical compliance rates, and doctor reports are preserved permanently. You can expand the section and reactivate any medication at any time.

### Flexible Add Medicine Placement:
When the navigation '+' button is hidden via Preferences, an **"Add Medicine"** button appears cleanly directly below your active medications roster (and above the Discontinued Medications section). On an empty roster, the friendly initial "Add Your First Medication" button guides you.

### Form Validation Feedback & Confirmation:
When adding or editing a medication or patient profile, Dosezy immediately highlights any missing or invalid required fields (such as medicine name, dosage, or scheduled days) with clear red border frames and helpful error labels. This guides you directly to the required correction instead of leaving the save button disabled without explanation.

---

## 6. Critical Full-Screen Alarms, Volume Rocker Silence & Custom Tones

### Grouped Alarms & "Take All":
When multiple medications are scheduled for the exact same minute:
- Dosezy rings with a **single grouped full-screen alarm** instead of multiple overlapping sound alerts.
- The screen displays an interactive checklist with pill names, dosages, meal instructions, and photos.
- **TAKE ALL (Green Button)**: Confirms all scheduled medicines in that slot with 1 tap and deducts stock automatically.
- **SNOOZE (Orange Button)**: Pauses the alarm for your chosen snooze duration.
- Individual pills can also be checked off one by one if taking only a subset.

### Slide to Take & Slide to Snooze:
To prevent accidental dismissals when waking up or half-asleep:
- Dosezy features dedicated sliding action tracks: slide the green slider to the left to confirm intake (or "Take All"), and slide the orange slider to the right to snooze.
- The two sliding actions are separated into distinct full-width tracks with clear directional arrows.
- If you prefer immediate 1-tap buttons instead of gestures, you can turn off **Slide to Take & Snooze** in **Menu > Preferences > Notifications & Alarms**.

### Hardware Volume Rocker Silence:
If an alarm rings during a meeting or while resting, press the **Volume Up** or **Volume Down** button on your phone. Dosezy instantly silences the ringtone and stops vibration without dismissing the alarm or requiring you to unlock your screen.

### Back-Gesture Snooze:
Pressing your device's physical or gesture **Back** button during an active alarm automatically triggers a safe snooze for your configured duration, ensuring doses are never accidentally dismissed into a missed state.

### Persistent Nagging Alarms:
If you tend to sleep through alarms or get sidetracked when a reminder rings:
1. In **Menu > Preferences > Notifications & Alarms**, turn on **Nagging Reminders**.
2. Choose your **Nagging Interval**: Repeat every `5 minutes`, `10 minutes`, or `15 minutes`.
3. Choose your **Maximum Repeats**: Set the alarm to repeat `1`, `2`, `3`, `5`, or `10` times, or select **Until taken** for continuous follow-up until you confirm the dose.

### ADHD & Distraction Intake Safeguard:
Have you ever tapped "Take" on a pill reminder, walked toward the kitchen, gotten distracted, and wondered later if you actually took it? Dosezy includes a dedicated countdown timer safeguard:
1. In **Menu > Preferences > Notifications & Alarms**, switch on **Intake Countdown Safeguard**.
2. Select a countdown length: `60 seconds`, `120 seconds` (2 minutes), `180 seconds` (3 minutes), or `300 seconds` (5 minutes).
3. When you mark a dose as taken, Dosezy starts a quiet countdown timer on your screen. If you confirm, the dose is completed. If you get distracted and the countdown expires without final confirmation, Dosezy sounds an automatic re-alert to ensure you never miss your medicine.
4. **From a full-screen alarm**: swiping **Take** turns the alarm itself into a large countdown screen that stays on top of your lock screen and other apps. From there you can:
   - Tap **+1 Min** to add another minute.
   - Tap **Confirm Taken** once you have actually swallowed the dose.
   - Tap **Back** (or use the system back gesture) to return to Dosezy's Home screen. The countdown keeps running in your notification shade.
   If the timer runs out first, the alarm rings again. Swiping **Take** on that re-alert starts a fresh countdown, so a dose is only recorded when you explicitly confirm it.

### On-the-Fly Custom Snooze Options:
Need more or less time to take your pills? Turn on **Custom Snooze Options** in **Menu > Preferences > Notifications & Alarms**. When an alarm rings, Dosezy displays quick chips (`5m`, `10m`, `15m`, `20m`, `30m`) directly on the alert screen so you can pick the exact pause time you need on the fly.

### Customizable Reminder Styles (Alarms vs Notifications):
Under **Menu > Preferences > Notifications & Alarms > Reminder Style**, you can customize how reminders alert you:
- **Full-Screen Alarm**: Rings with high-priority full-screen alerts and continuous audio that bypasses Do Not Disturb. Ideal for critical medications.
- **Notification**: Delivers a standard notification banner with a gentle alert tone, respecting Do Not Disturb. Ideal for vitamins and supplements.
- **Per-Medicine Override**: When adding or editing any medication, you can override your profile default to set specific medications to Alarm or Notification independently.

### Customizable Alarm Duration & Audio Volume:
Go to **Menu > Preferences > Notifications & Alarms**:
- **Alarm Sound Duration**: Choose how long alarms ring before auto-stopping:
  - `30 seconds`, `1 minute`, `2 minutes`, `3 minutes`, `5 minutes`, or **Continuous loop**.
- **Alarm Sound Volume**: Dedicated slider to set the ideal volume level.

### Custom Ringtone Selection:
Choose the exact sound you want to wake you up:
- Select from Dosezy's built-in alert chimes (*Gentle Chime*, *Crystal Pulse*, *Alert Beep*, *Harmonic Rise*), system alarms, notification tones, or your own custom device ringtones.
- Includes live audio preview playback directly inside the selector.

### Dynamic Snooze Presets:
Configure your preferred snooze duration under **Menu > Preferences > Notifications & Alarms > Default Snooze Duration**:
- Choose `5 minutes`, `10 minutes`, `15 minutes`, `20 minutes`, or `30 minutes`. Your preferred duration is dynamically reflected on alarm buttons and notification actions.

---

## 7. Notification Reliability Shield & Diagnostics

To guarantee alarms ring reliably even during Android deep sleep (Doze mode):
- A persistent **Notification Reliability Shield** button is visible on the top bar across all main screens.
- When green, all system permissions are verified.
- Tapping the shield opens a live diagnostic checklist:
  - **Exact Alarms**: Verifies precision alarm dispatch permission.
  - **Notifications**: Verifies notification channel status.
  - **Battery Optimization**: Checks if background power restrictions are disabled so Android does not kill Dosezy in the background.
- Direct links provide 1-tap access to your device's settings, including manufacturer-specific guides for Samsung, Xiaomi, Motorola, Huawei, OnePlus, and Oppo devices.

---

## 8. Pill Inventory, Automatic Refill Warnings & Pharmacy Refill Orders

Dosezy includes automatic inventory management and prescription refill order generation so you never run out of vital medications:

### Tracking Inventory & Refill Warnings:
1. In the Add/Edit Medicine screen, turn on **Track Stock Inventory**.
2. Enter your **Current Stock** count (e.g., `60` tablets).
3. Enter your **Refill Warning Threshold** (e.g., `10` tablets).
4. **Auto-Deduction**: Whenever you tap **Taken** (from alarms or the Home screen), Dosezy automatically subtracts your dosage amount from your stock.
5. **Low Stock Alerts**: When remaining stock reaches or drops below your threshold, an orange **`⚠️ Refill Warning: X left`** badge is displayed on your Home screen and Medicines list.

### Dosezy Pharmacy Refill Order:
Generate a Medicine Order List to send to your Pharmacist or Chemist over email or chat (WhatsApp, etc.):
1. Tap **Menu > Pharmacy Refill Order** (or open it directly from the **Medicines** screen).
2. **Multi-Profile Family Consolidation**: Combine prescriptions for multiple family members into one order list, or select a single profile.
3. **Refill Filter**: Switch between **Low Stock Only** (medicines at or below their warning threshold) and **All Active Medicines**.
4. **Select Supply Duration**:
   - Choose presets (`15d`, `30d`, `60d`, `90d`) or tap **Custom** to enter any duration from **1 to 365 days** with `+` / `-` quick steppers.
   - **Smart Bottle & Countable Unit Supply**: Computes liquids and drops into whole bottles and shows current stock cleanly in countable inventory units (`tablets`, `capsules`, `bottles`, `sachets`, etc.) rather than milligram strength.
5. **Custom Quantities & Privacy Toggle**: Fine-tune each medicine's order count with `-` / `+` steppers and choose whether to include dosage details or your remaining home stock.
6. **Message Preview, Share & Copy**: Check the live formatted order preview, then tap **Share** to send it to your pharmacist or chemist via email or chat (WhatsApp, Telegram, SMS), or **Copy Text** to paste anywhere.

---

## 9. Interactive Schedule Calendar & TalkBack Accessibility

Tap **Schedule** in the bottom navigation bar to view your full medication calendar:
- **Week & Month Views**: Switch smoothly between the compact **Week** strip and full **Month** calendar grid. Tap any date to inspect past or future doses.
- **Clear Dosage & Action Controls**: Every schedule item displays medication name, dosage, time, any recorded note, and status buttons (including recorded skip reasons) for easy one-tap management.
- **Retrospective Missed Dose Logging & 48-Hour Clinical Guard**: Missed doses from yesterday or earlier within a 48-hour clinical window can be tapped directly on the calendar to open the dose action dialog. You can mark the dose as taken (which automatically deducts stock and tags `[Logged retrospectively]` for physician audit transparency) or skipped with an explanation. Entries older than 48 hours are locked to preserve clinical integrity.
- **Color-Coded Adherence Dots**:
  - 🟢 **Green**: All scheduled doses taken on time.
  - 🟧 **Orange**: Taken late.
  - 🔴 **Red**: Missed doses.
  - 🔵 **Blue**: Clinically skipped doses.
- **Fast Date Switching**: Tapping any day instantly loads that date's chronological schedule.
- **Strong Borders Accessibility**: In **Menu > Preferences > Appearance**, turn on **Strong Borders** to draw high-contrast border frames around scheduled calendar days, cards, buttons, and fields.
- **TalkBack Screen Reader Support**: For visually impaired users, every status badge and icon announces its exact status (e.g., *"Taken"*, *"Late"*, *"Skipped"*, *"Missed"*, *"Pending"*), rather than generic labels.

---

## 10. Adherence Analytics & Multi-Ring Scores

Tap **Analytics** from the Menu to view comprehensive compliance charts:
- **Time Range Selector**: View metrics across **Today**, **7 Days**, **30 Days**, **90 Days**, and **All Time**.
- **Multi-Ring Breakdown**: Compares adherence rates across multiple timeframes side-by-side.
- **Total Progress Ring**: Displays your cumulative adherence percentage (e.g., `94% Adherence`).
- **Detailed Dose Metrics**: Total counts of **On-Time**, **Late**, **Skipped**, and **Missed** doses.
- **Per-Medicine Compliance**: See individual compliance rates for each medicine to identify specific challenges.

---

## 11. Structured Preferences & Dose Tracking Settings

The **Preferences** screen is organized into searchable sections (`General`, `Appearance`, `Notifications & Alarms`, `Dose Tracking`):
- **General**:
  - **Language**: Selection across 12 languages (or System Default).
  - **Time Format**: System Default, 12-Hour (AM/PM), or 24-Hour.
- **Appearance**:
  - **Theme**: System Default, Light Mode, or Dark Mode.
  - **Timeline View**: Vertical progress timeline for daily medications on the Home screen (also toggleable from the Home top bar).
  - **Collapsible Time Slots**: Allow collapsing and expanding time groups in Timeline View (off by default to prevent missed doses).
  - **Strong Borders**: Show crisp uniform borders around cards, fields, buttons, and scheduled calendar days for high-contrast clarity.
  - **Hide Navigation Add Button**: Hide the center '+' button for a balanced 4-tab bar and place **"Add Medicine"** directly on the Medicines screen.
- **Notifications & Alarms**:
  - **Reminder Style**: Choose between Full-Screen Alarms (continuous ringtones bypassing Do Not Disturb) and standard Notifications (alert tone respecting Do Not Disturb), with per-medication overrides.
  - **Slide to Take & Snooze**: Dedicated sliding action tracks on full-screen alarms to prevent accidental dismissals (enabled by default; turn off for standard tap buttons).
  - **Nagging Reminders**: Repeat reminders every 5, 10, or 15 minutes up to 10 times or until confirmed taken.
  - **Intake Countdown Safeguard**: Automatically re-alerts after 60s, 120s, 180s, or 300s if you get distracted before taking your medicine.
  - **Mask Details on Lock Screen**: Protect sensitive prescription names and strengths from displaying on your lock screen until unlocked.
  - **Default Snooze Duration**: Choose 5, 10, 15, 20, or 30 minutes.
  - **Alarm Sound**: Select custom ringtones, system alerts, or built-in chimes with audio preview.
  - **Alarm Sound Duration**: Set ring length (30s to 5m or continuous loop).
  - **Sound Volume**: Dedicated alarm volume slider.
- **Dose Tracking**:
  - **Allow Dose Undo**: Toggle whether taken or late doses can be undone from dose cards or reminder snackbars (default is disabled for safety). Includes a confirmation dialog before reversing status and restoring pill stock.
  - **Add Note on Dose Taken**: Prompt for notes (meal context, side effects, symptoms) whenever a dose is marked as taken (default is disabled).
  - **Allow Dose Skipping**: Toggle the clinical dose skipping option.
  - **Consider Late After**: Select how long after the scheduled time a dose is considered late before shifting from pending. Choose from granular intervals: `15 minutes`, `30 minutes`, `45 minutes`, `1 hour`, `1.5 hours`, `2 hours`, `3 hours`, or `4 hours` (default is **3 hours**).
  - **Consider Missed After**: Select when an untaken dose transitions to missed. Choose between `30 minutes`, `45 minutes`, `1 hour`, `1.5 hours`, `2 hours`, `3 hours`, `4 hours`, `6 hours`, `8 hours`, or `12 hours` (default is **6 hours**).

---

## 12. International Emergency Dialing & Profile Contacts

In urgent situations, Dosezy provides rapid, 1-tap emergency calling:

1. Tap **Menu > Emergency Contacts**.
2. **Official Emergency Services**:
   - Dosezy automatically detects your country or lets you select from 10 regions:
     - 🇮🇳 **India** (108 / 101 / 100 / 112)
     - 🇺🇸🇨🇦 **USA & Canada** (911)
     - 🇬🇧 **United Kingdom** (999 / 112)
     - 🇪🇺 **European Union** (112)
     - 🇨🇳 **China** (120 / 119 / 110)
     - 🇯🇵 **Japan** (119 / 110)
     - 🇷🇺 **Russia** (103 / 101 / 102 / 112)
     - 🇧🇷 **Brazil** (192 / 193 / 190)
     - 🇧🇩 **Bangladesh** (999)
     - 🇦🇺 **Australia** (000)
3. **Personal Emergency Contacts**:
   - Tap **"+ Add Emergency Contact"** to save personal numbers (family doctor, primary caregiver, son, daughter, neighbor).
   - Emergency contacts are scoped per user profile, ensuring personal doctor numbers remain isolated between household members.

---

## 13. Managing Multiple Family Profiles & Deletion Safeguards

Manage medications for your whole household on a single phone:

1. Tap **Menu > Switch Profile**.
2. Tap **Add Profile** to create a profile for an elderly parent, child, or partner.
3. Enter their Name, Age, Gender, and optional Profile Picture.
4. Tap any profile card to switch active users. Tapping the currently selected profile returns smoothly to your dashboard. Each profile maintains its own separate medicine list, schedules, stock counts, personal emergency contacts, and adherence history.
5. **Deletion Safeguards & Countdown Protection**:
   - Single-profile accounts cannot delete their only profile (at least one profile must always remain active).
   - Deleting a secondary profile requires opening profile settings and waiting through a deliberate **5-second safety countdown** before the confirm button enables with an explicit **"Delete Profile"** action, eliminating accidental loss of medical histories.

---

## 14. Full ZIP Backup, Selective Restore & Conflict Resolution

Protect your records or transfer them seamlessly to a new phone:

### Automatic Cloud & Self-Hosted Server Backups:
1. Go to **Menu > Backup & Restore**.
2. The **Automatic** tab displays network and cloud backup options, including upcoming end-to-end encrypted Cloud Sync and Self-Hosted server backups.

### Exporting Manual Backups:
1. Go to **Menu > Backup & Restore** and select the **Manual** tab.
2. Tap **Export Backup** to generate a complete encrypted ZIP archive containing all profiles, active & archived medicines, compliance logs, and emergency contacts.
3. Use the direct system share sheet or save the file to Google Drive, internal storage, or email.

### Selective Profile Restore & Conflict Resolution:
1. On your new phone, install Dosezy, open **Menu > Backup & Restore**, and switch to the **Manual** tab.
2. Tap **Restore Backup** and select your backup ZIP file. Dosezy inspects the archive with an in-front loading spinner.
3. The **Select Profiles to Import** dialog displays each profile found in the archive.
4. For each conflicting profile, choose your preferred strategy:
   - **Create New Profile**: Imports the profile as a separate new user with an updated name.
   - **Merge Records**: Intelligently merges incoming medicines and history into the existing profile.
   - **Replace Profile**: Overwrites existing data with the backup's state.
5. Tap **Import Selected** to complete the restore.

---

## 15. Doctor PDF Reports & CSV Adherence Logs

Export health records for doctor visits or personal analysis:

1. **Doctor PDF Report**: Go to **Menu > Export Data** and select **PDF Report** to generate a clean, printable medical report with current prescriptions, dosages, meal instructions, skipped dose summaries, and adherence rates.
2. **CSV Adherence Data**: Export a spreadsheet-compatible CSV file containing full timestamps, statuses, and clinical skip reasons.
3. **JSON Raw Archive**: Export standard JSON data for clinical integration or offline archiving.

---

## 16. Home Screen Widget & Profile Binding

Dosezy includes an interactive home screen widget that lets you review your daily medication schedule at a glance without opening the app:

### Adding the Widget to Your Home Screen:
1. Long-press any empty space on your Android home screen and select **Widgets**.
2. Scroll to **Dosezy** and drag the widget onto your home screen.
3. The **Widget Profile Selection** configuration screen will automatically appear.

### Choosing a Widget Profile:
- **Active App Profile (Dynamic)**: The widget automatically displays the medication schedule of whichever patient profile is currently selected inside the app.
- **Specific Family Member Profile**: Lock the widget to a specific family member (e.g., Mom, Dad, Child). The profile name is prominently displayed in the header (`Dosezy • Dad`), allowing family caregivers to place distinct widgets side-by-side for different members of the household.

### Widget Features & Interaction:
- **Smooth Vertical Scrolling**: When multiple medications are scheduled throughout the day, scroll vertically directly on the widget to view all upcoming doses.
- **Real-Time Dose Status**: Displays medicine name, scheduled intake time (with 12-hour or 24-hour formatting), and prescribed dose.
- **Completed & Empty States**: When all doses for the day are taken, the widget displays a clean checkmark confirmation.
- **One-Tap App Navigation & Profile Switching**: Tap anywhere on the widget or on a specific medicine row to launch Dosezy. If the widget is configured for a specific family member, Dosezy immediately switches to that family member's profile upon opening.

---

## 17. Help, Support, About Dosezy & Updates

Under the **More** section in **Menu**:
- **Help & Support**: Step-by-step guides, FAQs, and developer contact.
- **About Dosezy**:
  - **Core Pillars**: Highlights Dosezy's core architectural commitments:
    - 🛡️ *100% Offline & Private* (zero accounts, zero cloud dependencies, on-device encryption).
    - ⏰ *Reliable Alarms & Timezones* (exact alarm dispatch, deep sleep bypass, timezone preservation).
    - 👨‍👩‍👧 *Multi-Profile Family Care* (independent medicines, logs, and emergency contacts for every family member).
    - ♿ *Accessibility First* (48dp touch targets, high contrast, TalkBack screen reader support).
  - **Meet the Developer**: Creator and lead maintainer attribution (`Saad` / `@saad2134`) with direct GitHub repository links.
  - **Open-Source License**: Licensed under the MIT License with tamper-resistant bytecode author attribution.
- **Check for Updates**: 1-tap check across Google Play, F-Droid, or GitHub Releases.


---

### Need Help?
Go to **Menu > More > Help & Support** in the app or contact developer support at **reach.saad@outlook.com**.

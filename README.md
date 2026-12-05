# Bottom Keyboard

An Android keyboard (IME) for dual-screen handhelds such as the Ayaneo Pocket DS. It draws a
full-screen keyboard on the **bottom screen**, so the app on the top screen never shrinks or
scrolls out of the way. On single-screen devices it falls back to a normal keyboard along the
bottom of the screen.

> Status: v0.1, written without access to the Android toolchain or the device. The Kotlin
> parses cleanly, but it has **not been compiled or run yet**. Expect a first-build error or
> two and some on-device tuning. See "Iterating" below.

## Build the APK

### Option A: GitHub Actions (no local setup)

1. Create a GitHub repo and push this folder to it (the `main` branch).
2. Open the repo's **Actions** tab, then the **Build APK** run, and download the
   `bottom-keyboard-apk` artifact. (You can also trigger it by hand: *Run workflow*.)
3. Unzip it to get `app-debug.apk`.

### Option B: Android Studio

Open this folder in Android Studio (Ladybug or newer), let it sync, then **Build > Build APK(s)**.

### Option C: command line

With the Android SDK installed (`ANDROID_HOME` set) and JDK 17:

```
./gradlew assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```

## Install and set up on the Pocket DS

1. Copy the APK to the device and install it (allow "install unknown apps" for your file
   manager), or `adb install app-debug.apk`.
2. Open **Bottom Keyboard**. Tap **Enable the keyboard** and switch it on.
3. Tap **Choose it as the active keyboard** and pick Bottom Keyboard.
4. Open any app on the top screen, tap a text field. The keyboard should appear on the bottom
   screen. Use the "Try it" field in the app to test.

If it appears on the wrong screen, or not at all, open the app and look at **Keyboard screen**
(pick the display yourself) and **Diagnostics** (copy that text when asking for help).

## What it does

- Full-screen keyboard on the secondary display, using Android's `Presentation` API.
- Falls back to an overlay window on that display if it refuses Presentation windows
  (needs "Display over other apps"; the settings screen has a button for it).
- Falls back to an inline keyboard if there's no second screen, or if the app you're typing in
  is already on the keyboard's screen.
- Letters, numbers, two symbol pages (second page has F1-F12, Ins/Del, PgUp/PgDn).
- Top row on every page: Esc, Tab, Ctrl, Alt, arrow keys, Home, End.
- Shift / Ctrl / Alt: tap once = next key only, tap again = locked, third tap = off.
  Ctrl and Alt send real modifier key events, so Ctrl+C / V / X / A work.
- Auto-capitalisation where the text field asks for it; number layout for number/phone fields.
- Multi-touch (two-thumb typing), pop-up over pressed keys, haptics, key repeat for
  Backspace and arrows, light/dark theme (follows the system by default).
- Enter performs the field's action (Go / Search / Send) when it has one.

## How it works

| File | Role |
| --- | --- |
| `BottomKeyboardService.kt` | The IME. Decides which screen the keyboard goes on, turns taps into text and key events through the `InputConnection`. |
| `KeyboardHost.kt` | The window on the other screen: `KeyboardPresentation` (preferred) and `OverlayHost` (fallback). |
| `KeyboardView.kt` | Custom-drawn keys, multi-touch, repeat, pop-ups, vector icons. Holds no state of its own. |
| `KeyboardLayouts.kt` | The layouts, as plain Kotlin lists. This is the file to edit to change keys. |
| `SettingsActivity.kt` | Setup buttons, screen picker, options, diagnostics. |
| `Prefs.kt`, `Model.kt` | Settings storage and small data types. |

The trick: the IME's own window (the one Android puts on the app's screen) is made a 1px
placeholder, so the app doesn't resize. The real keyboard is a separate non-focusable window on
the bottom display, so the app keeps input focus while you tap keys there.

## Iterating (vibe-coding loop)

- Build error: paste the error text back and it'll get fixed.
- Behaviour problem: paste the **Diagnostics** text from the settings screen. It lists every
  display with its flags and says what the service did the last time it showed the keyboard.
- Likely first tweaks: which display "Automatic" picks, key sizes and spacing, extra layouts
  or languages, long-press accents, a one-handed/split layout.

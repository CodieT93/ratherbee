# Maestro UI Verification Flows — Ratherbee

These flows are ready to execute against a connected Android emulator or device (`360dp` width profile recommended, tested at both `1.0x` and `1.3x` font scale):

```bash
# 1. Install play debug/release APK
adb install -r android/app/build/outputs/apk/play/debug/app-play-debug.apk

# 2. Run at 1.0x font scale
adb shell settings put system font_scale 1.0
maestro test ux-audit/artifacts/maestro/

# 3. Run at 1.3x font scale (standing button-wrapping constraint)
adb shell settings put system font_scale 1.3
maestro test ux-audit/artifacts/maestro/

# 4. Capture Accessibility Tree dump for target-size & label verification
adb shell uiautomator dump /sdcard/window_dump.xml && adb pull /sdcard/window_dump.xml ux-audit/artifacts/
```

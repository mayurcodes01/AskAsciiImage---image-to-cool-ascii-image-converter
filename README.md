# AskAsciiImage — Liquid Glass Edition

Turn any photo into text art. Pick a style, type your own characters, add motion, and export as PNG, a high-quality animated GIF, or an MP4 video — all on your Android phone, fully offline.

**Version 3.0 · Made by [mayurcodes01](https://github.com/mayurcodes01)**

---

## Features

### Image to text
- **12 ready-made styles:** Classic, Cyberpunk, Matrix, Amber CRT, Blueprint, Newspaper, Sunset, Rainbow, Vaporwave, Sketch, Pop Colour, Noir
- **Colour modes:** Colour, Gray, Duotone, Rainbow, Matrix, Mono
- **Built-in character sets:** Classic, Detailed, Blocks, Dots, Binary, Kana, Symbols, Hash
- **Tuning:** detail (columns), brightness, contrast, colour boost, edge detection, dither noise, invert, flip
- **FX:** neon glow, scanlines, vignette
- **Surprise button** for a random look
- Pinch to zoom the preview, double-tap to reset

### Custom characters (new in 3.0)
Choose **Chars → Custom** and type anything: letters, words, emoji, symbols, Hindi/Marathi.
- Your characters are automatically sorted by how much ink they use, so any text works as shading
- **Fill the picture with my text** repeats your words across the image
- **Keep my order** uses the characters exactly as typed (dark → light)

### Animations (new in 3.0)
Open the **Motion** tab for 9 effects with live preview and speed control:

| Effect | What it does |
|---|---|
| Wave | Rows ripple sideways |
| Ripple | Rings spread from the centre |
| Pulse | Breathing brightness |
| Sweep | A bright band scans down |
| Rain | Digital rain falling over the picture |
| Glitch | Random row shifts and character swaps |
| Twinkle | Cells flash randomly |
| Colour cycle | Hues rotate continuously |
| Scroll | The picture marquees sideways |

Every effect loops seamlessly.

### Export
| Output | Details | Saved to |
|---|---|---|
| PNG | 2× resolution still of the current frame | `Pictures/AskAsciiImage` |
| GIF | Seamless loop, 640 / 960 / 1280 px, 10–24 fps, own 256-colour palette per frame | `Pictures/AskAsciiImage` |
| MP4 | H.264, loop repeated to ~5 s | `Movies/AskAsciiImage` |

A **Share** button appears after each export. You can also copy the art as plain text.

### Design
Liquid-glass panels with a prismatic edge and a light that follows your finger, a floating dock, spring animations, haptics, and a backdrop that takes its colour from the active style.

---

## Build the APK

1. Double-click **`BUILD_APK.bat`**
2. First run downloads about 1 GB (JDK 17, Android SDK, Gradle) into `%LOCALAPPDATA%\AskAsciiTools` and reuses it afterwards
3. Your APK appears next to the bat file: **`AskAsciiImage-Liquid.apk`**
4. Copy it to your phone and tap it, or plug in the phone with USB debugging and answer **Y** when asked

You can also open the folder in **Android Studio** (File → Open).

> Keep `release.keystore` (created on first build) if you want to update the app later.

---

## Tech

- Kotlin + Jetpack Compose (Material 3), no icon library
- Minimum Android 10 (API 29), target API 34
- Own rendering engine (`Engine.kt`), own GIF encoder with median-cut palettes and LZW (`Export.kt`), MP4 via `MediaCodec` / `MediaMuxer`
- No internet permission, no tracking: everything runs on-device

```
app/src/main/java/com/askascii/image/
├── MainActivity.kt   UI: screen, panels, Motion tab, About
├── Glass.kt          Liquid-glass look, controls, icons
├── Engine.kt         Image → text rendering, effects, custom characters
└── Export.kt         GIF + MP4 encoders, save and share
```

---

## Credits

- Made by **mayurcodes01**
- Fonts: [Geist and Geist Mono](https://github.com/vercel/geist-font) (SIL OFL 1.1)
- Liquid-glass look inspired by [sudarshanmg/liquid-glass](https://github.com/sudarshanmg/liquid-glass)

# MONITUM Brand Identity & Application Icon System

**Tagline:** *Remember Every Commitment.*

## Design Metaphor

MONITUM blends the discipline of a **legal dossier / case binder** with a **four-level indented task hierarchy** and a **time-commitment hourglass badge**:

1. **Binder Clip & White Dossier Sheet**: Structured personal and legal case accountability.
2. **Four Staggered Hierarchy Rows (Coral Nodes + Graded Sage Bars)**: Visually represents MONITUM's signature 4-level hierarchy (*Group → List → Task → Subtask*), progressively indented from Level 1 to Level 4.
3. **Warm Amber Hourglass Badge**: Represents timely reminders, deadlines, and recurring follow-ups without visual anxiety.

## Color Specification

| Token / Role | Hex | Usage |
|---|---|---|
| Brand Sage Background | `#7A9A82` | Adaptive icon background, in-app brand emblem badge |
| Dossier Page White | `#FFFFFF` | Foreground page & monochrome cutout base |
| Flat Page Shadow | `#5C7A65` | Elevated sheet shadow |
| Deep Forest Clip | `#3D5A46` | Top binder clip & hourglass caps |
| Warm Amber Accent | `#E3B45F` | Reminder hourglass badge |
| Coral Hierarchy Dots | `#D98B7E` | Level 1–4 hierarchy markers |
| Deep Sage Primary UI | `#556E62` | Light-mode Material 3 primary & notification tint |

## Asset Inventory (`monitum-icon/`)

- `preview/monitum_icon_original_100pct.svg` — Original V1.0–V1.1 vector source backup (100% central artwork scale)
- `preview/monitum_icon.svg` — Editable vector master source (V1.1.1: central artwork uniformly scaled to 90% around `(54, 54)`)
- `preview/monitum_icon_1024.png` — 1024×1024 high-resolution master PNG
- `preview/play_store_512.png` — 512×512 store listing asset

## V1.1.1 Optical Scaling Adjustment

- Outer 108×108 canvas and `#7A9A82` adaptive background remain full-bleed without margins.
- Central dossier + clip + hierarchy rows + hourglass badge artwork is uniformly scaled to **90%** (`pivot=(54,54), scale=0.9`) across SVG, adaptive `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`, `monitum_icon_1024.png`, `play_store_512.png`, `mipmap-*dpi`, and `MonitumBrandMark.kt` (via `R.drawable.ic_launcher_foreground`).
- `res/values/ic_launcher_background.xml` — Adaptive background color (`#7A9A82`)
- `res/drawable/ic_launcher_foreground.xml` — Adaptive foreground vector (108×108dp)
- `res/drawable/ic_launcher_monochrome.xml` — Android 13+ themed monochrome vector (`evenOdd` cutout fixed)
- `res/drawable/ic_stat_monitum.xml` — 24×24dp pure white notification status-bar icon
- `res/mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` — Adaptive launcher descriptors
- `res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher*.png` — Legacy density bitmaps

## Android Integration

Integrated directly into `app/src/main/res/`, `NotificationHelper.kt` (`R.drawable.ic_stat_monitum`), and `MonitumBrandMark.kt`.

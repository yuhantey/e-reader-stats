<p align="center"><b>English</b> · <a href="README.zh-Hant.md">繁體中文</a> · <a href="README.zh-Hans.md">简体中文</a></p>

<h1 align="center">e-reader-stats</h1>

<h3 align="center">Your Boox reading, on one page.</h3>

<p align="center">
  Real reading hours, your most read book, when you like to read and your highlights,<br>
  taken from NeoReader on your own device. Nothing is uploaded.
</p>

<p align="center">
  <a href="https://github.com/yuhantey/e-reader-stats/releases/download/latest/e-reader-stats.apk"><b>⬇ Download for Boox</b></a>
  &nbsp;·&nbsp;
  <a href="#install-on-your-boox">Install guide</a>
  &nbsp;·&nbsp;
  <a href="#how-it-works">How it works</a>
</p>

<p align="center">
  <img src="docs/images/journal.png" alt="Reading Journal with a coastal woodcut, book covers, reading charts and awards" width="375">
  <br><sub>Android rendering with sample data.</sub>
</p>

## What you get

| | |
|---|---|
| **Your numbers** | Books read, hours read, highlights, days in a row, pages read, finished and not finished. |
| **All time or one year** | Use the top-right menu to choose a year or **All time**. The journal opens on this year if it has records. |
| **Most read** | Up to three confirmed rankings. Tap an illustrated cover for the full title, author and a matching highlight from that period. |
| **When you read** | Tap the monthly, hourly or weekday chart for a reading time. The coast changes with your peak reading hour. |
| **What you read** | Choose authors or genres when both are available. Percentages use the time with known labels. |
| **Your awards** | Most Highlights, Latest Night, Most Read Lately, Fastest Read, Slowest Read, Most Highlighted Chapter. |
| **All books** | Expand the list of identified books and tap a title to see its details. |
| **Highlight wallpapers** | Tap **••• → Wallpapers** to turn one of your highlights into a sleep screen in EB Garamond, with the date. Choose it once in Boox Settings, and the app changes the quote by itself every day. |
| **Your language** | English, 繁體中文 or 简体中文. It follows your Boox by default; change it in **••• → Language**. Book titles and highlights stay as you read them. |

Everything is drawn in pure black and white, so it stays sharp on e-ink.

## Install on your Boox

1. On your Boox, open this page and tap **[Download for Boox](https://github.com/yuhantey/e-reader-stats/releases/download/latest/e-reader-stats.apk)**.
2. Open the downloaded file and follow the screens below.
3. Long-press the new **e-reader-stats** icon and tap **Unfreeze**. Boox pauses new apps until you do this.
4. Open it. Your stats load straight away. Tap **••• → Refresh** after reading more.

### You'll see a few warnings. That's normal.

Android shows these for any app that doesn't come from the Play Store:

| Screen | What to tap | Why it appears |
|---|---|---|
| "File might be harmful" | **Download anyway** | Your browser says this about every app file from the web |
| "For your security, your device isn't allowed to install unknown apps from this source" | **Continue** (or **Settings**, then turn on **Allow from this source**) | Only the first time. Android asks you to allow installs from your browser |
| "Do you want to install this app?" | **Install** | Android's normal install screen |
| "App scan recommended" | **Scan app** | Google Play Protect offers to check new apps |
| "Looks safe" / "No harmful apps found" | **OK** | **Google has scanned it and found nothing harmful** |
| "App installed" | **Open** | Done |

The app has **no internet permission**, so it can't send your data anywhere. You can check this in the [app's manifest](android/app/src/main/AndroidManifest.xml).

Updates install straight over the old version, so you keep your place.

Tested on a **Boox Go 7** (Android 13). Other Boox models may work, but haven't been tested yet.

## How it works

NeoReader, the app Boox uses to open your books, keeps three lists as you read. e-reader-stats asks Boox for permission to read them (`com.onyx.READ_APP_DATA`), the same way a phone app asks to see your photos.

| List | What's in it |
|---|---|
| **Library** | Your books, authors and progress |
| **Reading log** | Every page you read, when, and for how long |
| **Highlights** | What you marked, with chapter and date |

Hours and highlights include activity even when its book cannot be identified. The book count, list and rankings only include books with a reliable ID. One ID is one file, even if Boox logs it under its file name and its real title. A library book and a reading-log book are matched by ID, by a document ID they share, or by title and author when that is the only possible match on both sides; two books with the same title stay apart. If a book still has no clear leader, the app says how much reading time it couldn't tie to a book. This can make the book count lower than on the Boox. The app never guesses a book from the wording of a highlight. A wallpaper without a confirmed source has no book attribution.

The year filter uses the reader's local calendar. Speed awards use the first recorded reading session and an explicit finish event, even across years. A dash means a count is unavailable or the completion status is uncertain.

**Daily wallpaper.** With **Change the quote every day** on, the app checks for a new local date at midnight without waking your Boox. If it slept overnight, give it time to update after waking, then put it to sleep again. Android can delay background work. Opening the app also checks for a missed update. Tap **Make my wallpaper** to change it manually.

If the date looks old, open `Pictures/e-reader-stats/e-reader-stats.png` before opening the app. If the picture has today's date, reselect it in Boox Screensaver settings. If the picture itself is old, check that the app is unfrozen and open **••• → Wallpapers → Troubleshooting** for the last saved date and background job.

**Storage:** the wallpaper is one small picture (about 0.1 MB) in `Pictures/e-reader-stats`, replaced each time, so it never piles up. Tap **Remove my wallpapers** before uninstalling, or delete that folder.

**Privacy:** the app has no internet permission. It only reads on your device, and it can't send your data anywhere.

Boox doesn't document these lists, so a firmware update could change them. If numbers ever look wrong, open **••• → Wallpapers → Troubleshooting** in the app to see a data check, and open an issue with the result.

## Project layout

```
android/             Boox app (Kotlin)
docs/images/         Images for this page
.github/workflows/   Builds the app on every push
```

## Licence

[MIT](LICENSE). The bundled font, [EB Garamond](https://github.com/octaviopardo/EBGaramond12), is under the SIL Open Font License. A copy is in [`licenses/`](licenses).

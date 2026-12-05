<div align="center">
  <img src="docs/assets/mhentai-logo.svg" width="96" height="96" alt="Mhentai Logo" />
  <h1>Mhentai</h1>
  <p><strong>Material 3 Expressive multi-source Android client for nhentai.net, E-Hentai / ExHentai, and Hitomi.la</strong></p>
  <p>
    <a href="https://erbenefattore.github.io/Mhentai/"><strong>Website</strong></a> ·
    <a href="https://github.com/ErBenefattore/Mhentai/releases/tag/v0.1.0-beta.2"><strong>Download Beta APK (v0.1.0-beta.2)</strong></a>
  </p>
</div>

---

## Features

- **Multi-Source Engine**: Seamlessly switch between **nhentai.net**, **E-Hentai / ExHentai**, and **Hitomi.la** from the Explore and Search headers.
- **1-to-1 Site-Native Tag Autocomplete**:
  - **nhentai**: `tag:`, `artist:`, `parody:`, `character:`, `group:`, `language:`, `category:`, `pages:>N`, `uploaded:7d`.
  - **E-Hentai / ExHentai**: `female:`, `male:`, `mixed:`, `other:`, `location:`, `artist:`, `cosplayer:`, `parody:`, `character:`, `group:`, `language:`, `reclass:`, `temp:`, `uploader:` via `api.php` `tagsuggest` + `EhTagTranslation`.
  - **Hitomi.la**: `female:`, `male:`, `tag:`, `artist:`, `series:`, `character:`, `group:`, `language:`, `type:` via `tagindex.hitomi.la` + binary `.nozomi` indexes.
- **Automatic Cloudflare & ExHentai Session Solver**: Built-in WebView captures `cf_clearance` + matching User-Agent on `403`/`503` challenges and verifies ExHentai account eligibility.
- **Material 3 Expressive UI**: Dynamic Material You color-adaptive icon (including Android 13+ monochrome), Pure Black AMOLED mode, and responsive grids.
- **Reader & Offline Library**: RTL, LTR, and Webtoon strip modes, offline downloads, and on-device ML Kit / Gemini page translation.

## Local Build

```bash
./gradlew testDebugUnitTest assembleDebug
```

Requires **JDK 21** and **Android SDK 36** (`platforms;android-36`).

# RetroCrate — Roadmap

Where RetroCrate is, and where it's going. The original "path to v1" roadmap is done, and so is the
**2.1 UI overhaul**: a Steam Big Picture-style store built for the AYN Thor and a controller. This doc
tracks what comes next.

> **Update this doc** whenever a slice lands, scope shifts, or a decision settles an open question.
> Doc and code ship together. Design rules for anything with a screen live in [DESIGN.md](DESIGN.md).

---

## The bar

RetroCrate is a **single-user, private, never-distributed** personal backup tool. "Launch-ready"
means quality, not reach: as reliable, fast and delightful as something you'd pay for, for one
person, on the **AYN Thor** (landscape, Switch-style controls), every time.

1. **It never silently fails.** Every download succeeds, or fails with a specific, fixable message and a retry.
2. **It finds what you own.** If a game is on any configured source, RetroCrate gets it, big and split releases included.
3. **It's fast.** Usable Home in seconds, instant search, no jank.
4. **It delights.** Discovery pulls you toward games you forgot about; it feels like a console store, not a scraper.
5. **It heals itself.** When a source changes (it will), the app says so and is easy to diagnose.

It's a **store, not a launcher**: no Play button, no "Jump back in". Downloads land where your
launcher (ES-DE, the Thor's frontend) picks them up. Ideas that turn it into a launcher are out of scope.

> **On distribution:** public distribution of a ROM-download app carries real legal exposure. It
> stays private unless that's deliberately decided, as its own track.

---

## Where things stand (2.1.0-beta.8)

**Shipped in the 2.1 overhaul:**
- **The store UI:** Home (featured carousel, shelves, titles always shown), Game page, Library (with saved collections),
  Downloads, Search, Settings, source picker. Fullscreen with its own clock and battery. Full D-pad navigation (Up returns
  to the top of a page before the tabs), Switch button layout, Nintendo-style sounds, optional haptics.
- **Library maps your files to games**, including ones not downloaded through RetroCrate, and shows a check on games you own.
- **Downloads:**
  - keep going in the background and with the screen off (foreground service + one-time battery-optimization request)
  - pick up where they stopped after a dropped connection (HTTP Range, in-session)
  - run **one at a time, in order**, each showing its place in line
- **More than one download per game:** updates, DLC and other versions download alongside the game ("Updates & DLC" /
  "More downloads"), each with its own progress and history.
- **Sources:**
  - NXBrew's link page has an ad and redirect blocker.
  - Vimm's Lair works behind its new Cloudflare check: the page opens in-app, you pass the check, and the download starts by itself.
- **GitHub Actions release workflow** (nightly prerelease + tagged releases). Waiting on its signing secrets.

**Still fragile:**
- **The queue lives in memory.** If Android kills the app, queued downloads are forgotten and a half-done one starts over.
- **Vimm's needs you for every download.** Auto skips it; each pick shows the check page.
- **The in-app web pages (Vimm's, NXBrew) need the touchscreen.** The D-pad can't reach the check box or the ad page.
- **No integrity check** against No-Intro/Redump hashes.
- **Each part of a split NXBrew game has its own ad page,** so a 3-part game means three taps through ads (chained, one after another).
- **Cold start cost:** about 200 MB of churn building the catalog in memory.
- **Source changes are invisible** until a download fails.
- **Updating the app is manual:** you install each APK by hand.

---

## Tracks, roughly prioritized

Each track is a set of small, separately shippable slices.

### Track A — Downloads you can trust (highest impact)
- **A1 — A queue that survives anything.** Save the queue and each download's byte offset. Pick both back up after the app is
  killed or the Thor restarts (the in-session Range resume already exists). Add **reorder** (move up/down) and
  **pause/resume** in Downloads.
- **A2 — Integrity check.** Partly done: truncated `.nsp` files are rejected, as is any transfer shorter than its declared
  size. Still to do: check CRC/MD5 against No-Intro/Redump where the source or OpenVGDB has it, and show a "Verified" badge.
- **A3 — Multi-part joining.** ✅ Done in 2.2.0-beta.4. NXBrew `Part1`/`Part2` rows, `.partN.rar`, `.rar`+`.r00`, and
  `.001/.002` sets (archive or raw split) from NXBrew, debrid and Internet Archive download as one item under one progress
  bar, extract or join into the game, and the parts are deleted.
- **A4 — Switch: complete in one go.** The groundwork is in (extras download alongside, into `Updates/` and `DLC/`). Next:
  1. After the base game, offer "Also get the latest update and DLC?" in one step.
  2. Use titledb's version data for an **"Update available" badge** when a newer update than the one on the device exists.
- **A5 — Smarter Auto.** If the top source's file fails verification or extraction, try the next source automatically.
- **A6 — Every failure is logged and explained.** Audit the download path so no failure reaches the screen without a log line and a fixable message.

### Track B — Controller-first web pages
*The only places the D-pad doesn't work today.*
- **B1 — Controller cursor for in-app pages.** A thumbstick-driven pointer (A = tap) on the Vimm's check and NXBrew link
  pages, so no download needs the touchscreen.
- **B2 — Fewer checks.** Keep Vimm's session cookies and use them for later downloads, so the check shows up rarely. Once
  that works, let Auto use Vimm's again.

### Track C — Discovery & delight
- **C0 — Honest popularity.** *(Done in 2.2.0-beta.1.)* "Popular now" and Featured used Internet Archive's
  all-time download counts, so decades-old uploads (Oregon Trail, Lode Runner, Cool World) showed up on repeat.
  - Popularity is now Wikipedia page views over the last 30 days. Articles that aren't about a single video game
    (films, characters, series) are dropped.
  - The lookup runs weekly in GitHub Actions (`tools/popularity`, `.github/workflows/popularity.yml`) and publishes
    `popularity.json` on the `data` branch. The app downloads that one file, so the rails show in about a second.
  - Home now has **Popular now** (this year and the two before) and **Trending classics** (older games).
  - Featured mixes both with the newest releases and skips games it showed recently.
- **C0b — No hand-kept lists.** *(Done in 2.2.0-beta.3.)* Every list of names the catalog and sources relied on
  now comes from data:
  - Shovelware: a Switch publisher is a mill when hundreds of its games have almost no Wikipedia articles, a
    statistical test against the whole eShop. Indies with a few games are never flagged. New Arrivals gives each
    publisher one slot.
  - Languages, Switch 2 Editions and bundles come from titledb's own fields (language list, shared program id).
  - Internet Archive collections are found by searching for the console's name. Junk items are rejected because
    their titles add words that aren't part of the game's name.
  - File hosts come from Real-Debrid's and Premiumize's published host lists. Torrent trackers come from a daily
    tested public list plus the indexer site's own trackers.
- **C1 — Wishlist "now available."** A check you trigger yourself that flags wishlisted games a source can now provide, Steam-style.
- **C2 — Discovery Queue.** Steam's signature: step through games you haven't seen, weighted toward the platforms and genres
  you own. One button per game: wishlist, skip, or install.
- **C3 — "Because you own…"** Franchise siblings and same-developer picks from your library and collections.
- **C4 — Motion pass.** Shared-element Home → Game page transition; progress fill morphing into "On your device".

### Track D — Library
- **D1 — Storage view.** Space used per platform, free space on each folder or SD card, biggest games first.
- **D2 — Manage files.** Delete a game, with its updates and DLC, from the Library, with a clear confirmation.
- **D3 — Backup & restore.** Export wishlist, collections, settings and history to a file in your folder; restore after a reinstall.

### Track E — Resilience
- **E1 — Source health check.** A "Test sources" button in Settings that tries a known game on each source and reports
  working, down, or changed.
- **E2 — Parser fixtures from real pages.** Saved real pages per source, so a site change fails a test instead of a download.
- **E3 — Hide broken sources** in the picker, with the reason, instead of showing empty results.

### Track F — Speed
- **F1 — Room for the catalog.** Query the catalog instead of loading 33k games on every start. This removes the startup churn.
- **F2 — Indexed search** (Room FTS).
- **F3 — Hilt** for ViewModels and repositories (optional cleanup once F1 lands).

### Track G — Shipping & updates
- **G1 — Signing secrets for CI.** Add the four `RC_*` secrets so every push builds a signed nightly (tabled until you're at your PC).
- **G2 — In-app update check.** Settings shows "Update available", based on the latest GitHub release, and downloads and opens
  the APK. No more installing by hand.

---

## The next 5 (recommended order)

1. **A1 — Queue that survives anything.** With one-at-a-time downloads, a lost queue now costs the most.
2. **B1 — Controller cursor for in-app pages.** The last place the Thor needs a finger.
3. **A4 — Switch complete in one go + "Update available".** Builds straight on the new extras.
4. **G1 + G2 — Signed nightlies and in-app updates.** Ends the send-the-APK loop.
5. **E1 — Source health check.** Vimm's just showed how sites change without warning.

---

## Backlog (no fixed order)
- Jackett/Prowlarr indexer if you self-host one.
- More torrent indexers, for resilience.
- Notes and custom tags per game.
- Second-screen use on the Thor's smaller touch display (e.g. download progress or box art while browsing).

---

## How to use this doc
- When a slice lands, mark it here in the same commit.
- New ideas that don't fit a track go to the backlog. Don't add scope to a slice that's already open.

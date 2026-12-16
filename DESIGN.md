# RetroCrate — Design Principles

**Standing rule for every change in this repo.** Any PR that touches what the user sees, hears, or
feels must line up with this doc. If a change can't meet it, say why in the PR. Don't quietly
lower the bar.

> Mindset: **Apple's Human Interface Guidelines**, built with Material 3 / Compose on Android.
> Look: **Steam Big Picture / Steam Deck**, made for a handheld held in landscape and driven by a
> controller. Primary device: **AYN Thor** (main screen 1920×1080 AMOLED; a second, smaller touch
> screen below). Design for the main screen first; the second screen is a bonus surface, never required.
> Four pillars, in priority order when they conflict: **Accessibility → Usability → Clarity → Delight.**

**RetroCrate is a store, not a launcher.** It finds and downloads games into the folders your
launcher (ES-DE, RetroArch, the device front end) already watches. The UI never implies you can play
from here: no "Play", "Continue", "Jump back in", or playtime. The payoff of a finished download
is "it's on your device, in the right folder, ready for your launcher."

**Nothing hardcoded; everything dynamic and timeproof.** This applies to all code, not only the UI.
- **Never special-case a specific game, title, publisher, franchise or release** in code: no lists of
  "notable" names, no fixed title sets, no per-game exceptions. Lists like that are fragile, rot as
  the catalog grows, and turn into junk code.
- **Decide from data and signals that update themselves.** The catalog sources, their own metadata
  fields (titledb's `languages`, `isDemo`, title IDs), Wikipedia's view counts and descriptions,
  the files actually on the device.
- **No fixed numbers that age.** Rank and take the top N instead of "more than 1,500 views". Measure
  time relative to today ("the last 3 years"), never a fixed year.
- **One source of truth.** When something outside the app (a CI job, a script) needs the same
  configuration, generate it from the app's code and test that the copy is current. Never keep a
  second copy by hand.
- **What is fine to write down:** facts of a format or protocol (file extensions, an API's field
  names and states, a site's URL layout) and security allowlists. Keep each in one place, next to
  the code that uses it.

---

## 1. The four pillars

### Accessibility (non-negotiable)
- **Contrast:** body text ≥ 4.5:1, large text and icons ≥ 3:1, against the *actual* background
  (including text over art: always lay a scrim under it).
- **Targets:** ≥ 48 dp minimum, 56 dp for primary actions. Spacing between targets ≥ 8 dp.
- **Every interactive element is reachable by D-pad** in a predictable order, and shows a focus
  state you can see from arm's length. Touch is the second input, not the only one.
- **TalkBack:** every image has a `contentDescription` (or is marked decorative); custom
  components expose role, state, and actions (`semantics { }`). Progress is announced.
- **Respect system settings:** font scale up to 200% without clipping (no fixed-height text
  containers); "Remove animations" turns motion into crossfades or instant changes; never rely
  on color alone (pair it with an icon, label, or shape).

### Usability
- **One obvious primary action per screen.** On a game page it's *Download*, shown as the green
  button. Everything else is quieter.
- **Shown, not memorized:** a controller-hint bar (Ⓐ Open · Ⓑ Back · Ⓨ Search · L1/R1 tabs)
  sits at the bottom of controller-driven screens.
- **No dead ends.** Every empty, error, or loading state says what happened and offers the next
  step (Retry, Change source, Open settings).
- **Keep the user's place.** Scroll position and focus are restored on back navigation and tab
  switches.
- **Forgiving:** destructive actions are undoable (snackbar Undo) rather than confirmed with a
  dialog, wherever possible.
- **The D-pad reaches everything.** Scrolling lists start *below* the top bar, never underneath it:
  Compose can't move focus from the top bar into a lazy list that runs under it. (They may run on
  under the hint bar, whose fade sits over them.) D-pad Up always returns to the top of the page
  before reaching the tabs.
  `ControllerNavigationTest` walks the real frame with D-pad presses; extend it for new screens.

### Clarity
- **Content is the interface.** Box art and screenshots are the stars; chrome stays dark,
  quiet, and minimal.
- **Hierarchy through type, weight, and space** before color, borders, or boxes.
- **Plain language.** "Couldn't reach Vimm's Lair" beats "Network error (-1)". Sentence case
  everywhere except the app's wordmark.

### Delight (earned, never slathered)
- **The art sets the mood:** the backdrop takes on the color of the focused game (Palette
  extraction from its art), so the whole screen picks up that game's colors.
- **Motion has physics:** spring-based (`spring(dampingRatio = 0.8f, stiffness = Medium)`),
  200–350 ms, interruptible. Focus lifts a card (scale 1.06 + glow); press squishes it slightly (0.97).
- **Haptics on commit by default:** starting a download, finishing a download, adding to the
  wishlist. Scroll ticks exist only as an opt-in setting (Settings → Interface → Scroll vibration),
  off by default.
- **Celebrate the payoff:** a finished download gets a moment (the button turns into a check,
  plus a soft haptic), not just a status change.

---

## 2. Visual language: "Crate"

| Token | Value | Use |
|---|---|---|
| `bg` | `#0A0C10` | App background. Near-black for AMOLED, but not `#000`, to avoid OLED smearing as content scrolls. |
| `surface` | `#12161D` | Cards, bars |
| `surfaceRaised` | `#1A1F28` | Sheets, focused rows |
| `surfaceHigh` | `#242B36` | Dialogs, inputs |
| `outline` | `#2C3440` | Hairline dividers only |
| `text` | `#EEF2F6` | Primary text (17.4:1 on `bg`) |
| `textSecondary` | `#A3ADBA` | Secondary text (8.6:1 on `bg`) |
| `textTertiary` | `#738091` | Captions, meta (4.9:1 on `bg`, 4.5:1 on `surface`; never on raised surfaces) |
| `focus` | `#66C0F4` | Focus ring, selection, links: the signature cyan |
| `go` | `#A4E400 → #5BA300` | The **Download / Play** gradient. Reserved: nothing else is green. |
| `gold` | `#FFC83D` | Featured, verified, rare |
| `danger` | `#FF5A5F` | Errors, delete |

- **Platform colors:** each platform has one accent (SNES lavender, N64 green, PlayStation
  silver-blue, GBA indigo, Genesis cobalt…) used for chips and category tiles, so you can tell
  platforms apart at a glance.
- **Type:** **Barlow** (OFL, bundled) as the single family. Semi Condensed 700 for titles and
  hero text, regular Barlow 400/500/600 for UI and body. Scale: 34 / 26 / 20 / 17 / 15 / 13 / 11 sp.
- **Shape:** 10 dp radius on cards and capsules, 14 dp on sheets, fully rounded (pill) on buttons
  and chips.
- **Elevation is light, not shadow:** raised things get a lighter surface plus, when focused, a
  colored glow. No drop-shadow stacks.
- **Icons:** Material Symbols Rounded, 24 dp, one weight. No emoji in the UI.

## 3. Anti-slop checklist (reject a design if any of these are true)
- [ ] Purple-to-blue gradients, glassmorphism on everything, glowing blobs with no meaning.
- [ ] Generic marketing copy ("Unleash your gaming journey!"). Write like a person.
- [ ] Sparkle ✨ / emoji iconography, or icons that don't say what the button does.
- [ ] Everything centered in cards of identical weight, with no hierarchy.
- [ ] Decoration that doesn't come from the content (the art) or the state (focus, progress).
- [ ] Placeholder-looking gray boxes where art fails to load: use a typographic fallback
      tinted with the platform color instead.
- [ ] Visual identity copied wholesale. The *feel* is Steam's; no Valve logos, wordmarks, or
      proprietary fonts.

## 4. Process
- **Mockups first** for any new screen or major visual change: HTML mockups live in
  `design/mockups/`, rendered at the Thor main screen's 1920×1080, and are reviewed before the Compose work.
- **Render the real thing:** `app/src/test/.../ui/ScreenRenderTest.kt` draws actual Compose screens to
  PNG on the JVM (Robolectric + Roborazzi, no emulator). Run with
  `RC_ART_DIR=<thumbnails> ./gradlew :app:testDebugUnitTest --tests '*ScreenRenderTest*' -Droborazzi.test.record=true`;
  output lands in `app/build/outputs/roborazzi/`. Compare against the mockup before shipping.
- **Render at the Thor's real size:** the main screen is 1920×1080 px but only about **854×480 dp**
  (~360 dpi), and the app runs fullscreen. Renders use that size and go through the real app frame
  (`AppChrome`), so what they show is what the Thor shows.
- **Sound:** UI sounds are original synthesis (`design/sounds/make_sounds.py`), never sampled from
  other products. Controller-driven only; touch stays silent; one toggle in Settings turns them off.
- **Review every UI PR against §1–3**, and say in the PR how it meets each pillar (or why not).
- **Check it on the device:** D-pad through the whole flow, TalkBack pass, 200% font scale, and
  animations off, before calling a UI change done.

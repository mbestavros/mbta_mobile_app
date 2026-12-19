# Fork settings

A settings screen for the fork's own features, with no upstream edits.

## How to open it
- **Long-press the app icon → Settings.** A dynamic launcher shortcut that `ForkSettingsInitializer`
  publishes when the app starts. It isn't published again if the launcher already has it, because
  launchers limit how often an app may change its shortcuts.
- **The trip card's ⋯ menu → Settings**, on the fork's trip page (`liveUpdate`).

Upstream's More page can't be extended without an upstream edit (`MoreViewModel.getSections()` is
a fixed list, `Settings` is a closed enum). The fork also can't tell when the More page shows. See
`fork/planning/archive/fork-settings.md` for the options weighed.

## What it shows
1. Each feature's section, in `order`. Today: Live Updates (`liveUpdate/.../LiveUpdateSettings.kt`):
   - Show the tracked trip in the app (the chip)
   - Show on watch
   - Notification settings (Android's page for the Live Update channel)
   - Live Update diagnostics (a page with the log, Share and Clear)
   - Stop tracking, only while a trip is tracked, after a confirmation
2. **Upstream previews.** Upstream's feature flags: route search, time-ordered departures and
   debug mode. Upstream shows them only outside prod builds (`MoreSection.hiddenOnProd`), and the
   fork's release is a prod build. They are written through upstream's `SettingsCache`, so upstream's
   pages see a change at once. Upstream's "Hide maps" and "Station accessibility" stay on the More
   page.
3. **About.** The version and build (the upstream release the fork is based on), the git commit
   (`BuildConfig.FORK_COMMIT`), and links to the fork's source and releases.

## How it connects to the app
| Part | What it does |
|---|---|
| `ForkSettingsActivity` | Its own activity, not a layer over `MainActivity`: it hosts no upstream screen, so it needs none of `MainActivity`'s setup. Not exported. Sentry isn't started here (only `MainActivity` starts it); the release build has no Sentry anyway. |
| `ForkSettingsScreen` | A `Surface` that provides the content color (see "Dark mode" below), the header (upstream's More sub-page header: a Back button and the title), the sections, and one level of pages. Back on a page returns to the list. The open page is saved across rotation by its id. |
| `ForkSettingsRows` | `SettingsGroup`, `SettingsCard`, `SettingsSwitchRow`, `SettingsNavRow`, `SettingsValueRow`. They look like upstream's More page (`MoreSectionView`) and use upstream's `LabeledSwitch` and `MoreButton`. |
| `ForkSettingsStore` | `BooleanSetting`s in the fork's own SharedPreferences file (`fork_settings`), as `StateFlow`s. Not upstream's DataStore, so keys can't collide. Each feature names its keys `<feature>.<name>`. |
| `ForkSettingsSections` | The registry. A feature registers its `ForkSettingsSection` from its content provider's `onCreate`, which runs before any activity, so a cold start from the shortcut still lists it. The settings feature doesn't depend on any other feature. |
| `ForkSettingsShortcut`, `ForkSettingsInitializer` | The launcher shortcut, published off the main thread when the app starts |
| `feature.gradle` | `BuildConfig.FORK_COMMIT` (`git rev-parse --short=8 HEAD`, "unknown" outside git), and the Robolectric and Compose UI test dependencies |

### Dark mode
Upstream's `MyApplicationTheme` sets no content color, so a `Text` or `Icon` without a color is
black, which can't be read on the dark-mode background. Upstream's pages get the color from
`Scaffold`. This screen has no `Scaffold`, so its root is a `Surface` with `contentColor =
R.color.text`. Sections and pages inherit it, so their rows need no colors of their own. A test
(`in dark mode, text gets the theme's light text color`) fails if the root loses it.

### Add a feature's settings
1. Declare `BooleanSetting("<feature>.<name>", default)` values and read them with
   `ForkSettingsStore.get(context)`: `state(...)` in Compose, `get(...)` elsewhere.
2. Implement `ForkSettingsSection` (and `ForkSettingsPage` for a sub-page) with the row composables.
3. Register it with `ForkSettingsSections.register(...)` in the feature's content provider `onCreate`.

## Upstream APIs used
If upstream changes one, the fork doesn't compile:
- `SettingsCache` (`get`, `set`), `Settings.SearchRouteResults`, `Settings.TimeOrderedDepartures`,
  `Settings.DevDebugMode`, and their labels `SharedString.RouteSearch`,
  `SharedString.TimeOrderedDepartures`, `SharedString.DebugMode` with `SharedString.value`.
- In `androidApp`: `MyApplicationTheme`, `Typography`, `LabeledSwitch`, `MoreButton`, `MoreLink`,
  `ButtonDefaults.key()`, `R.string.back_button_label`, and the `fa_chevron_left`,
  `fa_chevron_right`, `arrow_up_right` and `gear` drawables and upstream's colors.

## Tests
`src/test/.../forkSettings/`: the store, the screen (headings, switches, pages, both Back paths,
About, the dark-mode text color), the activity and manifest, and the shortcut. Run them with
`./gradlew -I fork/android/fork.init.gradle :androidApp:testStagingDebugUnitTest --tests '*forkSettings*'`.
`fork/android/ci/check.sh` runs them too.

## Phone checklist
- Long-press the app icon: "Settings" opens the screen, also from a cold start (force stop first).
- Trip card ⋯ → Settings, then Back returns to the trip page.
- Rotate on the diagnostics page: it stays open.
- TalkBack: headings, each switch reads its label, note and state.
- Dark mode: the list, the diagnostics page and the Stop tracking dialog are readable.

# Fork feature: Android release build

This feature builds, signs and publishes the fork's own prod APK. It is a fork feature like any
other (see `fork/README.md`), so upstream files stay unchanged.

## What the fork build changes
The feature changes the `:androidApp` release build type:

- The application ID is `com.mbta.tid.mbta_app.mbestavros`. The app installs next to the official app.
- The app label is "MBTA Go (mbestavros)".
- Firebase uses placeholder values and analytics is deactivated. No data goes to MBTA's Firebase project.
- `BuildConfig.SENTRY_DSN` is empty, so the app never starts Sentry, even when `SENTRY_DSN_ANDROID`
  is set in `.envrc` or the environment.
- Sentry source bundles, upload tasks and Sentry plugin telemetry are off.

Files in `fork/android/release/`:

| File | Purpose |
|---|---|
| `feature.gradle` | Application ID suffix, empty Sentry DSN, Sentry plugin settings |
| `src/release/AndroidManifest.xml` | App label, analytics and messaging auto-init off |
| `src/release/res/values/fork-firebase.xml` | Placeholder Firebase values |
| `check-apk.sh` | Checks an APK's package, label, version name, analytics flag and that it has no Sentry DSN |

To use a different identity, change `applicationIdSuffix` in `feature.gradle`, `android:label` in
`src/release/AndroidManifest.xml`, and the expected values at the top of `check-apk.sh`.

If upstream renames something the fork scripts use, the build fails with a message that starts with
`fork:`. Fix the fork script that the message names.

Do not add a version name suffix. `AppVersion.parse()` accepts only `X.Y.Z`,
and the app crashes at launch if the version name has a suffix.

The workflow `.github/workflows/fork-android-release.yaml` has three jobs:

| Job | Runs repository code | Access |
|---|---|---|
| `build` | Yes | Read-only token, no secrets |
| `sign` | No | Signing secrets from the `android-release` environment |
| `release` | No | Token that can create releases, no secrets |

The `build` job gives `--init-script fork/android/fork.init.gradle` to Gradle, so CI does not need
the loader (see "Local setup"). Before the release build, the job checks the format of the fork
Kotlin files and runs the Live Update tests.

The app uses MBTA's production backend (`mobile-app-backend.mbtace.com`). The backend supplies the
Mapbox token and all transit data. The fork contains no API keys.

## Local setup
You need these tools:

- JDK 17. `.tool-versions` has the exact version that upstream uses.
- The Android SDK command-line tools. Gradle downloads the SDK platform and build tools.
- `rsvg-convert`, from the librsvg package.
- The GitHub CLI (`gh`). Log in with `gh auth login`.

On macOS, Homebrew can install them:
```
brew install --cask temurin@17 android-commandlinetools
brew install librsvg gh
```

Set `ANDROID_HOME` to the SDK folder and add `platform-tools` to `PATH` in your shell profile:
```
export ANDROID_HOME=<path to the Android SDK>
export PATH="$ANDROID_HOME/platform-tools:$PATH"
```
With the Homebrew package, the SDK folder is `$(brew --prefix)/share/android-commandlinetools`.

Accept the SDK licenses and install `adb`:
```
sdkmanager --licenses
sdkmanager platform-tools
```

Set your git identity before you commit. If you do not, git can use your machine's hostname,
and a push makes that hostname public:
```
git config user.name "<your name>"
git config user.email "<your GitHub noreply address>"
```

Do not install the `pre-commit` hooks unless you also install `xcodegen`.
The hooks run `xcodegen` after each checkout, merge and rebase.

Install the fork loader, so that Android Studio and every Gradle command apply the fork changes.
Without it, Android Studio builds do not include fork features. Create
`~/.gradle/init.d/mbta-fork.gradle` with this content:
```groovy
// Applies the MBTA Go fork build changes to any checkout that has fork/android/fork.init.gradle.
gradle.settingsEvaluated { settings ->
    def forkScript = new File(settings.rootDir, 'fork/android/fork.init.gradle')
    if (forkScript.exists()) gradle.apply(from: forkScript)
}
```
The loader has no effect on other projects. `fork.init.gradle` applies only one time, so you can
also give `--init-script` when the loader is installed. After you install the loader, sync the
project in Android Studio.

## Build locally
```
./gradlew --init-script fork/android/fork.init.gradle :androidApp:assembleProdRelease
```
The output is `androidApp/build/outputs/apk/prod/release/androidApp-prod-release-unsigned.apk`.
Check it with the same script that CI runs:
```
fork/android/release/check-apk.sh androidApp/build/outputs/apk/prod/release/androidApp-prod-release-unsigned.apk
```
Check: the last line starts with `check-apk: OK`.

## One-time GitHub setup
Do these steps in order. Set `REPO` first, and use it in each command:
```
REPO=<owner>/<repo>
```
Always give `--repo`. When a clone has an `upstream` remote, `gh` can select the upstream repository.

### 1. Disable upstream workflows
1. Open the Actions tab of the fork. If GitHub asks, enable workflows.
2. Disable the upstream workflows that have their own triggers. They need MBTA secrets or MBTA runners:
   ```
   for wf in android-dev-orange-deploy android-prod-deploy android-staging-deploy \
     ios-dev-orange-deploy ios-prod-deploy ios-staging-deploy test-older-ios ci cache-cleanup; do
     gh workflow disable "$wf.yaml" --repo "$REPO"
   done
   ```
3. Check the result:
   ```
   gh workflow list --all --repo "$REPO"
   ```
   Check: the nine workflows are not `active`. Keep the `workflow_call` workflows enabled
   (`build-android`, `build-ios`, `test-android`, `test-ios`, `pre-commit`, `zizmor`).
   They run only when another workflow calls them, and the workflows that call them are disabled.

### 2. Restrict GitHub Actions
1. Allow only GitHub-owned actions and the Gradle wrapper check. Require full commit SHA pins:
   ```
   P="repos/$REPO/actions/permissions"
   gh api -X PUT "$P" -F enabled=true -f allowed_actions=selected -F sha_pinning_required=true
   gh api -X PUT "$P/selected-actions" -F github_owned_allowed=true -F verified_allowed=false \
     -f 'patterns_allowed[]=gradle/actions/wrapper-validation@*'
   gh api -X PUT "$P/fork-pr-contributor-approval" -f approval_policy=all_external_contributors
   ```
2. In Settings > Actions > General, under "Workflow permissions":
   1. Select "Read repository contents and packages permissions".
   2. Turn off "Allow GitHub Actions to create and approve pull requests".

### 3. Protect the repository
1. In Settings > Advanced Security, turn on secret scanning and push protection.
2. In Settings > General > Releases, turn on release immutability.
3. In Settings > Rules > Rulesets, create a tag ruleset:
   1. Set enforcement to "Active".
   2. Target the tags that match `fork-android-v*`.
   3. Restrict creations, updates and deletions.
   4. Add the `Repository admin` role to the bypass list. A personal repository accepts roles, not people.
4. Do not block force pushes on `main`. A rebase on upstream needs a force push.
5. Turn on 2FA or a passkey for your GitHub account.

### 4. Create the signing key
1. Create a keystore outside the repo:
   ```
   keytool -genkeypair -v -keystore ~/mbta-go-fork.jks -alias release \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
   `keytool` can ask for one password only. A PKCS12 keystore uses one password for the keystore and the key.
2. Make the file private:
   ```
   chmod 600 ~/mbta-go-fork.jks
   ```
3. Back up the keystore and its password offline. Without them, installed copies cannot update.
4. Get the certificate fingerprint:
   ```
   keytool -list -v -keystore ~/mbta-go-fork.jks -alias release | grep 'SHA256:'
   ```

### 5. Create the environment and secrets
1. In Settings > Environments, create the environment `android-release`.
2. Under "Deployment branches and tags", select "Selected branches and tags".
   Add a rule of type "Tag" with the pattern `fork-android-v*`.
3. Add yourself as a required reviewer. If the search box finds nothing, use the API.
   This command keeps the tag rule:
   ```
   ID=$(gh api users/<your GitHub username> --jq .id)
   gh api -X PUT "repos/$REPO/environments/android-release" --input - <<EOF
   {
     "reviewers": [{ "type": "User", "id": $ID }],
     "deployment_branch_policy": { "protected_branches": false, "custom_branch_policies": true }
   }
   EOF
   ```
4. Add the environment secrets. Do not add repository-level copies:
   ```
   base64 < ~/mbta-go-fork.jks | gh secret set KEYSTORE_BASE64 --env android-release --repo "$REPO"
   gh secret set KEYSTORE_PASSWORD --env android-release --repo "$REPO"
   gh secret set KEY_ALIAS --env android-release --repo "$REPO"
   gh secret set KEY_PASSWORD --env android-release --repo "$REPO"
   ```
   The value of `KEY_ALIAS` is `release`. If `keytool` asked for one password only, use that
   password for `KEYSTORE_PASSWORD` and for `KEY_PASSWORD`.
5. Add the fingerprint from step 4 as a repository variable:
   ```
   gh variable set SIGNING_CERT_SHA256 --repo "$REPO"
   ```
   Enter the hexadecimal value only. Do not include `SHA256:`. Colons are permitted.

### 6. Test the workflow
1. Push the fork files to `main`:
   ```
   git push origin main
   ```
   If you push over HTTPS, the token needs the `workflow` scope. Add it with `gh auth refresh -s workflow`.
2. Run the workflow manually. A manual run builds the unsigned APK only:
   ```
   gh workflow run fork-android-release.yaml --repo "$REPO" --ref main
   gh run watch --repo "$REPO"
   ```
   Check: `build` passes. `sign` and `release` show as skipped.
3. Make a release. See "Release".

## Release
1. Get the upstream version name:
   ```
   grep 'versionName =' androidApp/build.gradle.kts
   ```
2. Make a tag from the commit to release. Use the version name and a build number.
   Increase the build number for each tag of the same version:
   ```
   git tag fork-android-v<version>-<n>
   git push origin fork-android-v<version>-<n>
   ```
   Example: `fork-android-v2.2.1-1`.
3. Wait for `build` to finish. Then approve the `android-release` deployment in the Actions run.
4. Download the APK from the GitHub Release.
5. Install the APK on your phone.

The workflow sets the version code from the tag: `fork-android-vX.Y.Z-N` gives
`X*1000000 + Y*10000 + Z*100 + N`. A higher version or build number always gives a higher code,
so the phone accepts the update. Y, Z and N must each be under 100, or the build fails.
The `build` job also fails if the APK's version name is not the `X.Y.Z` from the tag.

If a release fails, make a new tag with a higher build number. Do not run the old tag again.
A tag uses the workflow file from its own commit. An immutable release cannot be replaced.

## Update from upstream
Rebase only onto upstream **release tags** (`2.2.3`, not `upstream/main`), so each fork release
matches code MBTA shipped. `main` holds one fork commit on top of the upstream tag, so a rebase
replays one commit. Between rebases, work on `main` with normal small commits. Step 3 squashes
them again.

Do these steps in order. Each step has a check. Stop if a check fails.

### 1. Prepare
1. Add the upstream remote. Do this one time only:
   ```
   git remote add upstream https://github.com/mbta/mobile_app.git
   ```
2. Go to `main` and make sure the working tree is clean and matches GitHub:
   ```
   git switch main
   git fetch origin
   git status
   ```
   Check: "nothing to commit" and "Your branch is up to date with 'origin/main'".
3. Get the upstream tags and name the old and new base:
   ```
   git fetch upstream --tags
   git tag --list '[0-9]*' --sort=-v:refname | head -5
   OLD=$(git describe --tags --abbrev=0 --match '[0-9]*' main)
   NEW=<the newest tag, for example 2.2.4>
   ```
   Check: `$OLD` is the tag named in the fork commit's subject
   (`feat(fork): MBTA Go fork on upstream <OLD>`).

### 2. Look at upstream changes before you rebase
1. Workflow changes:
   ```
   git diff --name-status $OLD $NEW -- .github/workflows/
   ```
   Check: write down each line that starts with `A` (added). You must disable new workflows in step 6.
2. Files the fork build depends on:
   ```
   git diff --stat $OLD $NEW -- .tool-versions androidApp/build.gradle.kts \
     shared/src/commonMain/kotlin/com/mbta/tid/mbta_app/model/AppVersion.kt \
     androidApp/src/main/AndroidManifest.xml androidApp/src/main/res/values/google-services.xml
   ```
   Check: if a file is listed, read its diff. Look for a new Java version in `.tool-versions`
   (install it with asdf), and changes to the release build type, source sets, lint settings,
   the Sentry plugin, Firebase setup or the version format.
3. Optional: list the upstream changes riders get, for the release notes:
   ```
   git log --oneline --no-merges $OLD..$NEW
   ```
   The canary issue (see [fork/README.md](../../README.md)) usually already shows what breaks.
   The canary rebases onto upstream `main`, and this guide onto release tags. A canary failure
   caused by a commit that isn't in `$NEW` can be ignored for this release.

### 3. Squash and rebase
1. Keep the detailed history of this cycle, then squash it into one commit. The soft reset is
   only right if `main` descends from `$OLD` without merge commits, so check that first:
   ```
   git merge-base --is-ancestor $OLD main && test -z "$(git rev-list --merges $OLD..main)" \
     && echo OK
   ```
   Check: it prints `OK`. If not, rebase `main` onto `$OLD` first. Merge fork branches into
   `main` with a fast-forward or a rebase, not a merge commit.
   ```
   git branch archive/fork-history-$OLD main
   git reset --soft $OLD
   git commit -m "feat(fork): MBTA Go fork on upstream $NEW" \
     -m "Fork features: signed release build (fork/android/release), Live Update and the fork trip page (fork/android/liveUpdate), fork CI (.github/workflows/fork-*)."
   ```
   Check: `git diff archive/fork-history-$OLD HEAD` prints nothing.
2. Move the commit onto the new tag:
   ```
   git rebase --onto $NEW $OLD
   ```
   If it stops with a conflict, a fork commit edited an upstream file, or upstream added a file at
   a fork path. Cancel with `git rebase --abort`, and remove the upstream edit from the fork
   instead of resolving it.
3. Check that only fork files differ from upstream, and that there is one commit:
   ```
   git diff --stat $NEW -- . ':!fork' ':!.github/workflows/fork-*'
   git rev-list --count $NEW..HEAD
   ```
   Check: the diff prints nothing, and the count is `1`.

### 4. Port the fork
The rebase itself does not compile anything. Upstream API changes show up now, in `fork/`.
1. Compile the fork code, then its tests:
   ```
   ./gradlew -I fork/android/fork.init.gradle --quiet --console=plain :androidApp:compileStagingDebugKotlin
   ./gradlew -I fork/android/fork.init.gradle --quiet --console=plain :androidApp:compileStagingDebugUnitTestKotlin
   ```
   Each error in `fork/` is an upstream API change. Follow the upstream commit that made it
   (`git log $OLD..$NEW -S<symbol>`), and update the upstream API list in the feature's README,
   such as [liveUpdate/README.md](../liveUpdate/README.md). A message that starts with `fork:` means
   upstream changed something the fork Gradle scripts use.
2. Run the fork check:
   ```
   fork/android/ci/check.sh --quiet --console=plain
   ```
   - `MirroredUpstreamTest` fails when upstream changed code the fork copied. Diff upstream's
     block (`git diff $OLD $NEW -- <file>`), port any behavior change to the fork's copy, and only
     then update the fingerprint. A rename needs only the fingerprint.
   - `LiveTripKoinContractTest`, `UpstreamContractTest` or `TripDetailsViewContractTest` fail when
     upstream changed a behavior the feature relies on. Fix the feature, not the test.
   - Lint errors in `fork/` are fork bugs. Lint errors in upstream code are upstream's; the canary
     shows them too.
3. Commit the port with normal commits (`fix(fork): ...`). Step 5 squashes them.

### 5. Test locally
1. Check formatting. Delete the generated dependency file first, because it fails the format check.
   Git ignores this file and the build makes it again:
   ```
   rm -f shared/src/androidMain/kotlin/com/mbta/tid/mbta_app/model/Dependency.android.kt
   ./gradlew -I fork/android/fork.init.gradle spotlessCheck
   ```
   Check: `BUILD SUCCESSFUL`. To fix fork formatting, run `./gradlew -I fork/android/fork.init.gradle spotlessForkKotlinApply`.
2. Run the Android unit tests and lint on every variant:
   ```
   ./gradlew -I fork/android/fork.init.gradle --quiet --console=plain androidApp:check
   ```
   Check: `BUILD SUCCESSFUL`.
3. Build the fork release and check the APK:
   ```
   ./gradlew -I fork/android/fork.init.gradle --quiet --console=plain :androidApp:assembleProdRelease
   fork/android/release/check-apk.sh androidApp/build/outputs/apk/prod/release/androidApp-prod-release-unsigned.apk
   ```
   Check: the last line starts with `check-apk: OK` and shows the new version. Prod release lint
   treats `MissingTranslation` as fatal (since 2.2.3). Fork string files are English only, so
   each needs `tools:ignore="MissingTranslation"` on `<resources>`, as
   `liveUpdate/src/main/res/values/live_update_strings.xml` has.
4. Test on a phone. See "Test on a phone" and the Live Update phone checklist in
   [liveUpdate/README.md](../liveUpdate/README.md).
5. Squash the port commits into the fork commit:
   ```
   git reset --soft $NEW
   git commit -m "feat(fork): MBTA Go fork on upstream $NEW" \
     -m "Fork features: signed release build (fork/android/release), Live Update and the fork trip page (fork/android/liveUpdate), fork CI (.github/workflows/fork-*)."
   ```
   Check: `git rev-list --count $NEW..HEAD` is `1`.

### 6. Push
1. Push the archive branch, then the rebased `main`. The rebase changed the fork commit, so a
   force push is necessary:
   ```
   git push origin archive/fork-history-$OLD
   git push --force-with-lease origin main
   ```
   `--force-with-lease` stops the push if GitHub has commits that you did not fetch. Old release
   tags keep pointing at their old commits, so their releases and APKs stay.
2. Disable each new workflow from step 2.1 immediately. A workflow file must be on GitHub before
   you can disable it. If the push started the workflow, cancel the run:
   ```
   REPO=<owner>/<repo>
   gh workflow disable <file>.yaml --repo "$REPO"
   gh run list --repo "$REPO"
   gh run cancel <run id> --repo "$REPO"
   ```
3. Check that the `Fork Android Check` run on `main` passes. Run the canary by hand from the
   Actions tab; it should pass and close any open `upstream-canary` issue.
4. Rebase your feature branches on the new `main`:
   ```
   git switch <branch>
   git rebase --onto main archive/fork-history-$OLD
   ```

### 7. Release
Make a new release. See "Release". The build number restarts at 1 for each upstream version:
`fork-android-v<NEW>-1`.

### Rebase log
Add a line for each rebase, with what broke, so the next one knows what to expect.

| Date | From → to | What broke |
|---|---|---|
| 2026-12-12 | 2.2.1+ (`0e6bb5a3`) → 2.2.3 | Conflicts only from old fork commits that had edited and reverted upstream `DeepLinkState.kt` and `MapAndSheetPage.kt` (fixed for good by squashing). Upstream split stop details into StopOverview and RouteStop (`StopDetailsViewModel` → `StopCentricViewModel`, new `SheetRoutes`), moved `TripDetailsView` and `TripData`, and made the map defaults private (`MapDefaults`). 3 `MirroredUpstreamTest` fingerprints, all renames. Java 17 → 25. Lint found a fork `remember` bug that CI had missed, so CI now runs lint. |

## Test on a phone
1. Make a test keystore outside the repo:
   ```
   keytool -genkeypair -keystore /tmp/test.jks -alias release -keyalg RSA -keysize 2048 \
     -validity 30 -dname "CN=Test"
   ```
2. Sign the APK:
   ```
   BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
   "$BT/apksigner" sign --ks /tmp/test.jks --ks-key-alias release --out /tmp/test.apk \
     androidApp/build/outputs/apk/prod/release/androidApp-prod-release-unsigned.apk
   ```
3. Connect the phone with USB debugging or wireless debugging (`adb pair`, then `adb connect`).
   For wireless debugging, keep the screen on. The connection can drop while the phone sleeps.
4. Install the APK:
   ```
   adb install -r --no-incremental /tmp/test.apk
   ```
   A test-signed APK cannot update the release APK. Uninstall one before you install the other.
   An uninstall deletes the app's data.
5. Open the app. Check that the map and predictions load.
6. Open a station, select a direction and a trip, and tap Follow. Tap "Track this trip". Check
   that a Live Update shows.
   See [liveUpdate/README.md](../liveUpdate/README.md) for the full test.
7. If the app crashes, read the crash log:
   ```
   adb logcat -d -b crash
   ```
   Firebase "API key not valid" errors are expected. They come from the placeholder values.
8. Delete `/tmp/test.jks` and `/tmp/test.apk`.

## Known limitations
- Push notifications do not work. MBTA's backend sends them through MBTA's Firebase project.
- There is no crash reporting. The fork blanks the Sentry DSN.
- Links to `go.mbta.com` and `mobile-app-backend.mbtace.com` do not open the fork by default.
  Upstream declares them as verified App Links, and MBTA's `assetlinks.json` does not list the fork's
  signing certificate. You can turn them on by hand in Android's "Open by default" settings for the app.
- The Mapbox SDK can send its own telemetry. The fork does not change this.
- The fork depends on MBTA's backend. If MBTA adds app attestation or rate limits, the fork can stop working.
- CI does not run upstream's unit tests or emulator tests. Run the unit tests locally.
- For Live Update limitations, see [liveUpdate/README.md](../liveUpdate/README.md).

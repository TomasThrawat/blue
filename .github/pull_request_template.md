## Summary

<!-- What changed and why? -->

## Scope

- [ ] This PR is focused and does not include unrelated cleanup.
- [ ] Existing playback, account, download, and navigation boundaries are preserved.
- [ ] Manifest declarations, permissions, and package names are consistent (if Android components changed).
- [ ] No secrets, cookies, tokens, generated APKs, or local build output are committed.

## Verification

- [ ] `gradle --no-daemon :app:assembleDebug`
- [ ] `gradle --no-daemon :app:testDebugUnitTest` (when tests exist or are added)
- [ ] Relevant device behavior checked and described below.
- [ ] GitHub Actions Android CI passes.

**Checks actually run:**

<!-- List commands and device checks. Do not mark checks that were not run. -->

**Known limitations / follow-up:**

# Flaky tests and known defects

A test that sometimes fails without a code change is a bug: in the test, in the framework, or in Ledgerline (a race, a timing assumption). This page says how this repo handles one.

## Policy

1. **No automatic retries.** Surefire's `rerunFailingTestsCount` is set to `0` in `pom.xml`, Cucumber has no retry, and CI doesn't rerun failed jobs on its own. A retry turns "fails 1 time in 10" into a green build, and in a bank's test suite that one failure is often the interesting one: a race on a balance, a lockout counter that isn't atomic. A failure always shows up red, with its annotation on the PR.
2. **Rerunning by hand is for diagnosis, not for getting a green check.** Re-run a failed job once to see whether the failure repeats. Whatever the result, a failure you didn't expect gets an issue with the link to the failed run, so a pattern is visible.
3. **Reproduce before you fix.** Run the one test in a loop against a local Ledgerline until it fails:
   ```bash
   for i in $(seq 1 50); do mvn -q test -Dtest='LockoutAndRateLimitTest#parallelGuessesCannotOutrunTheLock' || break; done
   ```
   The usual causes here: shared state (every test must create its own customer through the test route, and never use `demo_user` or `jordan`), an assumption about timing (use the server's answer, not a sleep), or a real race in Ledgerline.
4. **Quarantine only with an issue, and only for a short time.** If a flaky test can't be fixed the same day and is blocking others, tag it `quarantine` (JUnit `@Tag("quarantine")`, Gherkin `@quarantine`) with a comment linking the issue. Quarantined tests:
   - are left out of PR, `main` and canary runs (`excludedGroups` in `pom.xml`, `cucumber.filter.tags` in `junit-platform.properties`);
   - still run **every night** in their own step and job-summary table, which can't fail the build, so there's evidence for the fix;
   - are fixed or deleted within two weeks. A test that stays quarantined longer isn't protecting anything.
   Never quarantine a test because it found a real Ledgerline bug: that's a known defect (below), and it's `@Disabled` with the reason in plain sight.
5. **Timing tests are built not to flake.** `ResponseTimeTest` warms up first, takes the median of 5 calls, and uses a budget (1000 ms) far above the normal response time on a CI runner. If it fails, something got much slower: look at the times in the failure message before you consider raising `LEDGERLINE_RESPONSE_BUDGET_MS`. The concurrency tests count outcomes (exactly 10 transfers succeed, exactly 2 guesses get a 401) rather than timing, so they don't depend on how fast the runner is.

## Known defects

Tests for behaviour Ledgerline doesn't have yet are written now and marked `@Disabled` with the reason, so they show up as **skipped** (with that reason) in every report instead of being forgotten. Each one is a change to make in [Ledgerline](https://github.com/abravebean/Bank-automation-test-bench), not here. When Ledgerline is fixed: bump the pin, remove `@Disabled`, and the test guards the fix from then on.

| Test | Defect in Ledgerline | Fix there |
|---|---|---|
| `InputAbuseTest.parserErrorsRevealNoInternals` | Malformed JSON (400) and bodies over 10 kB (413) are answered by Express's default error handler: an HTML page that, without `NODE_ENV=production`, includes the stack trace and `node_modules` paths. Every other error from the bank API is JSON. | An error handler at the end of the bank router that turns body-parser errors (`entity.parse.failed`, `entity.too.large`) into `{"error": "..."}` with the right status. |
| `InputAbuseTest.truncationKeepsUnicodeValid` | The memo is cut with `String.slice(0, 80)`, which counts UTF-16 code units, so an emoji at position 80 is split and a lone surrogate is stored (invalid Unicode in the ledger and in every response). | Truncate by code point: `Array.from(memo).slice(0, 80).join('')`, or refuse memos over 80 characters with a 400. |
| `LockoutAndRateLimitTest.passwordSprayingIsThrottled` | Lockout is per username only. One client can try one password against any number of usernames (password spraying) and is never slowed down. | A per-client limit on `POST /bank/api/login` that answers 429 with `Retry-After`. |

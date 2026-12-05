# Flaky tests and known defects

## Known defects

Tests for behaviour Ledgerline doesn't have yet are written now and marked `@Disabled` with the reason, so they show up as **skipped** (with that reason) in every report instead of being forgotten. Each one is a change to make in [Ledgerline](https://github.com/abravebean/Bank-automation-test-bench), not here. When Ledgerline is fixed: bump the pin, remove `@Disabled`, and the test guards the fix from then on.

| Test | Defect in Ledgerline | Fix there |
|---|---|---|
| `InputAbuseTest.parserErrorsRevealNoInternals` | Malformed JSON (400) and bodies over 10 kB (413) are answered by Express's default error handler: an HTML page that, without `NODE_ENV=production`, includes the stack trace and `node_modules` paths. Every other error from the bank API is JSON. | An error handler at the end of the bank router that turns body-parser errors (`entity.parse.failed`, `entity.too.large`) into `{"error": "..."}` with the right status. |
| `InputAbuseTest.truncationKeepsUnicodeValid` | The memo is cut with `String.slice(0, 80)`, which counts UTF-16 code units, so an emoji at position 80 is split and a lone surrogate is stored (invalid Unicode in the ledger and in every response). | Truncate by code point: `Array.from(memo).slice(0, 80).join('')`, or refuse memos over 80 characters with a 400. |
| `LockoutAndRateLimitTest.passwordSprayingIsThrottled` | Lockout is per username only. One client can try one password against any number of usernames (password spraying) and is never slowed down. | A per-client limit on `POST /bank/api/login` that answers 429 with `Retry-After`. |

# Talking about this project in an interview

**The 30-second version:** "My main portfolio project is a demo bank with a TypeScript and Playwright test suite. Bank QA teams mostly work in Java, so I wrote a second suite for the same API in Java with REST Assured, JUnit 5 and Cucumber. It covers boundary values, the daily limit, IDOR, lockout, idempotency and a 20-thread race condition test, plus JSON Schema contract tests. It runs on every push and nightly in GitHub Actions against a fresh copy of the bank."

Questions you might get:

- **Why REST Assured?** It's the standard Java library for API tests: given/when/then syntax, built-in JSON path and schema validation, and it plugs into JUnit. I wrapped it in a small `BankClient` so the tests read like the business rule, not like HTTP plumbing.
- **Why both JUnit and Cucumber?** Cucumber scenarios are the readable acceptance criteria a product owner can review. The edge cases (big boundary tables, concurrency, cookie flags) are clearer and faster as plain JUnit tests. Use each where it's strongest.
- **How do you keep tests independent?** Each test creates its own customer through a test-only API, so there's no shared data and no cleanup to forget. That's also what makes parallel runs safe.
- **How do you test a race condition?** Twenty threads wait on a `CountDownLatch`, all fire a $100 transfer from a $1,000 account at the same moment, and the test asserts exactly 10 got 201, 10 got 422, and the balance ended at exactly $0.00.
- **Why does the IDOR test expect 404 and not 403?** A 403 confirms the account exists. Returning 404 for someone else's account gives an attacker nothing to enumerate.
- **Why integer cents?** `0.1 + 0.2` isn't `0.3` in floating point. Banks store minor units, so the tests compare cents as `long` and convert with `BigDecimal`.

Back to the [project README](../README.md).

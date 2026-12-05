# Talking about this project in an interview

**The 30-second version:** "My main portfolio project is a demo bank with a TypeScript and Playwright test suite. Bank QA teams mostly work in Java, so I also tested it in Java: an API suite with REST Assured, JUnit 5 and Cucumber, and a UI suite with Selenium WebDriver and TestNG using Page Objects and parallel browsers. Together they cover boundary values, the daily limit, IDOR, lockout, idempotency, a 20-thread race condition, session cookies and JSON Schema contracts. Both run on every push and nightly in GitHub Actions against a fresh copy of the bank."

Questions you might get:

- **Why REST Assured?** It's the standard Java library for API tests: given/when/then syntax, built-in JSON path and schema validation, and it plugs into JUnit. I wrapped it in a small `BankClient` so the tests read like the business rule, not like HTTP plumbing.
- **Why both JUnit and Cucumber?** Cucumber scenarios are the readable acceptance criteria a product owner can review. The edge cases (big boundary tables, concurrency, cookie flags) are clearer and faster as plain JUnit tests. Use each where it's strongest.
- **How do you keep tests independent?** Each test creates its own customer through a test-only API, so there's no shared data and no cleanup to forget. That's also what makes parallel runs safe.
- **How do you test a race condition?** Twenty threads wait on a `CountDownLatch`, all fire a $100 transfer from a $1,000 account at the same moment, and the test asserts exactly 10 got 201, 10 got 422, and the balance ended at exactly $0.00.
- **Why does the IDOR test expect 404 and not 403?** A 403 confirms the account exists. Returning 404 for someone else's account gives an attacker nothing to enumerate.
- **How do you keep Selenium tests from being flaky?** Explicit waits on what the user would see, never sleeps. For example, the sign-in helper waits for the password field to clear, which the app does exactly when the server answers, so it never clicks a button that's still disabled from the previous attempt.
- **How do you run Selenium tests in parallel safely?** One `WebDriver` per thread through a `ThreadLocal`, and one customer per test, so no two tests share a browser or any data.
- **Why TestNG for UI and JUnit 5 for API?** TestNG's suite files, groups and parallel `@DataProvider`s are a natural fit for browser suites, and it's what many bank teams already use for Selenium. JUnit 5 is the default for service-level tests. Both run from Maven.
- **Why integer cents?** `0.1 + 0.2` isn't `0.3` in floating point. Banks store minor units, so the tests compare cents as `long` and convert with `BigDecimal`.

Back to the [project README](../README.md).

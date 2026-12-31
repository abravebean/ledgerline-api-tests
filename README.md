# Ledgerline Java Tests (REST Assured · Cucumber · Selenium · TestNG)

[![API tests](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/api-tests.yml/badge.svg?branch=main)](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/api-tests.yml?query=branch%3Amain)
[![Canary: Ledgerline main](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/canary.yml/badge.svg)](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/canary.yml)
[![Mutation score](https://img.shields.io/endpoint?url=https%3A%2F%2Fabravebean.github.io%2Fledgerline-api-tests%2Fbadges%2Fmutation.json)](https://abravebean.github.io/ledgerline-api-tests/mutation/)
[![Test report](https://img.shields.io/badge/report-latest-blue)](https://abravebean.github.io/ledgerline-api-tests/)

**Latest test report:** <https://abravebean.github.io/ledgerline-api-tests/> (results by class, the Cucumber report, and the mutation report; updated on every push to `main` and nightly).

Test automation in **Java 17** for **Ledgerline**, the fictional demo bank in my [Bank Automation Test Bench](https://github.com/abravebean/Bank-automation-test-bench) portfolio project. It covers the same banking risks as the TypeScript suite over there, written in the stack most bank QA teams use:

- **API suite** (this folder): Maven, JUnit 5, REST Assured, Cucumber (BDD), AssertJ
- **UI suite** ([`ui-tests/`](ui-tests)): Selenium WebDriver, TestNG, Page Object Model, parallel browsers

GitHub Actions starts a fresh Ledgerline server for each suite on every run: pull requests get a fast smoke subset of both, and every push to `main` and a nightly run get everything.

> Ledgerline is a demo bank made for testing. AI wrote its code and these tests. Nothing here touches a real bank.

## What it tests

| Area | Examples | Where |
|---|---|---|
| **Boundary values** | $0.00, $0.01, one cent under, at and over the balance, 3 decimal places, `1e2`, empty | `TransferAmountBoundaryTest` (`@ParameterizedTest` table), `transfers.feature` (Scenario Outline) |
| **Business rules** | $2,500.00 daily limit, same-account transfers refused, history running balances add up | `BusinessRulesTest`, `transfers.feature` |
| **Authorization (OWASP A01)** | A customer can't read or move another customer's money (IDOR returns 404, not 403); every route needs a session | `AuthorizationTest`, `security.feature` |
| **Sign-in security (OWASP A07)** | Lockout after 3 failures, same response for real and fake usernames, `HttpOnly` + `SameSite=Strict` cookie, sign-out kills the session server-side | `SignInSecurityTest`, `security.feature` |
| **Double spending (CWE-362)** | `Idempotency-Key` replay moves money once; 20 simultaneous $100 transfers from $1,000: exactly 10 succeed and the balance never goes negative | `IdempotencyAndConcurrencyTest` |
| **API contracts** | Responses validated against JSON Schemas (masked account numbers, integer cents, money format); every operation and status the suite relies on is in Ledgerline's published OpenAPI description, and the client's records have exactly the fields it requires | `ContractTest`, `src/test/resources/schemas/`, `OpenApiContractTest` |
| **Mass assignment (OWASP API3)** | Extra fields (`amountCents`, `owner`, `id`, `reference`, `role`, a chosen username) are ignored; a duplicated JSON key can't swap in someone else's account | `MassAssignmentTest` |
| **Negative amounts** | `-20` as a JSON number, `-0.01`, `−5.00` (Unicode minus), `(5.00)`, `+5.00`; negative or fractional opening balances | `NegativeAmountTest` |
| **Lockout and rate limiting** | A success resets the failure count; 30 parallel guesses still get only 2 tries; one locked username doesn't lock another; spraying one password across 101 usernames gets 429 with `Retry-After`, and only for that client | `LockoutAndRateLimitTest` |
| **Oversized, malformed and odd input** | 20 kB body is 413; malformed JSON, `null`, `[]` and `text/plain` are 400 with no money moved; fullwidth, Arabic-Indic and zero-width digits refused; emoji, bidi controls and NUL in a memo stored exactly; look-alike usernames don't sign in | `InputAbuseTest` |
| **Time-based rules** | Lockout opens after exactly 15 minutes, sessions end after 15 idle minutes, the daily limit resets the next day: tested without waiting, by moving one customer's clock on the server | `TimeBasedRulesTest` |
| **Response time** | Median of 5 calls to sign-in, accounts, history and transfer within a budget (1000 ms by default) | `ResponseTimeTest` |

Tests written for behaviour Ledgerline didn't have yet are kept `@Disabled` with the reason until it does; [docs/FLAKY_TESTS.md](docs/FLAKY_TESTS.md#known-defects) lists them. Three found real defects (HTML stack traces on parser errors, a memo cut in the middle of an emoji, no per-client sign-in limit), all now fixed in Ledgerline and guarded by these tests.

## UI suite: Selenium WebDriver + TestNG

| Area | Tests |
|---|---|
| **Sign-in** | Sign in and out; wrong password shows an error and clears the field; lockout after 3 failures even for the right password; password field is masked |
| **Transfers** | Receipt, both balances and the history row update; invalid amounts (`0`, `-20`, `12.345`, `abc`, `1e3`, one cent over the balance) refused with a clear message and `aria-invalid`; boundary amounts accepted (`0.01`, one cent under, exactly the balance); double-click moves money once; the daily limit explains how much is left |
| **Session security** | Opening another customer's account by URL shows "Account not found" (IDOR); Back after sign-out shows no data; the session cookie is `HttpOnly`, `SameSite=Strict`, scoped to `/bank` and invisible to `document.cookie` |

How it's built:

- **Page Object Model** (`pages/`): `LoginPage`, `AccountsPage`, `TransferPage`, `HistoryPage`. Tests read like the user's journey; locators live in one place and use the app's `data-testid` attributes.
- **Explicit waits only.** `WebDriverWait` on the real signal (the password field clearing when the server answers, the transfer form becoming visible after it's reset, the expected balance text), never `Thread.sleep`.
- **Parallel and isolated.** `testng.xml` runs methods four at a time (data-provider rows two at a time, so a 4-CPU runner never has more than about five browsers open). Each thread gets its own browser through a `ThreadLocal<WebDriver>`, and each test creates its own customer through the API, so tests never share state.
- **Data-driven.** `@DataProvider` tables for rejected and accepted amounts.
- **Groups.** `smoke` for the quick pre-merge check (`testng-smoke.xml`), plus `regression` and `security`.
- **Screenshot on failure.** A TestNG `ITestListener` saves a screenshot and the URL to `target/screenshots/`, uploaded by CI.
- **Selenium Manager** (built into Selenium 4) finds the right driver, so there's no driver binary to install. Chrome by default, also Firefox and Edge.

## How the API suite is built

```
src/main/java/com/ledgerline/api/       the test framework (mutation-tested, see below)
├── client/BankClient.java        REST Assured client: one instance = one signed-in customer
├── config/Config.java            Base URL and response-time budget from env vars, -D properties or defaults
├── model/                        Account, TestCustomer (Java records, mapped by Jackson)
└── support/                      Money (cents <-> "$1,250.00", no floating point), LedgerlineAvailable
src/test/java/com/ledgerline/api/
├── tests/                        JUnit 5 API test classes (need a running Ledgerline)
├── client/, config/, model/, support/   *UnitTest classes for the framework, no server needed
├── steps/                        Cucumber step definitions, parameter types, hooks
└── runner/RunCucumberTest.java   Runs the .feature files on the JUnit Platform
src/test/resources/
├── features/                     transfers.feature, security.feature (Gherkin)
└── schemas/                      JSON Schemas for the contract tests
```

Design choices worth knowing:

- **Every test creates its own customer** through a test-only route (`POST /bank/api/test/customers`, only on when the server starts with `DEMO_BANK_TEST_HOOKS=true`). Tests never share balances, daily-limit counters or lockout state, so the order they run in doesn't matter and none of them depend on seed data.
- **The client holds the session token itself** instead of a shared cookie store. Two `BankClient`s are two independent customers, and one client is safe to use from 20 threads at once in the concurrency test.
- **Money is integer cents.** Amounts are compared as `long`, and the `Money` helper uses `BigDecimal`, never `double`.
- **Cucumber steps share state through PicoContainer** (`ScenarioContext`), a new instance per scenario. Custom `{money}` and `{account}` parameter types keep the Gherkin readable: `When I transfer $250.00 from checking to savings`.
- **Smoke and regression tags.** Every test that needs Ledgerline is tagged `regression` (JUnit `@Tag`, Gherkin `@regression`); a handful, one per risk area, are also `smoke`. Pull requests run `smoke` plus the server-free `unit` tests; `main`, the nightly run and PRs labelled `full-regression` run everything.
- **Fail fast with a clear message.** Before any test runs, `LedgerlineAvailable` checks the server is up with its test hooks on, and explains how to start it if not.

## Mutation testing

The client and helpers are code too, and a bug there (say, `Money.toCents` off by a factor of ten, or a client that silently drops its session) would make real tests pass for the wrong reason. [PIT](https://pitest.org) checks that the framework's own unit tests would catch such bugs: it makes small changes (mutants) to the classes in `src/main` and reruns the `*UnitTest` classes against each one. A mutant the tests don't notice "survives".

- Scope: `client`, `config`, `model` and `support.Money`. The unit tests use a small in-process stub server (`StubLedgerline`, JDK `HttpServer`) instead of Ledgerline, so the run takes about a minute.
- CI runs it on every push to `main` and nightly. The current score is the badge at the top of this page; each run's job summary lists the score per class and any surviving mutants, and the full report is [published with the test report](https://abravebean.github.io/ledgerline-api-tests/mutation/).
- Locally: `mvn test-compile org.pitest:pitest-maven:mutationCoverage`, then open `target/pit-reports/index.html`.

There's no minimum score enforced yet. Once a few nightly runs have shown a stable number, set `<mutationThreshold>` in `pom.xml` a little below it so a drop fails the build.

## Run it locally

You need Java 17+, Maven, and Node.js 20+ (for Ledgerline).

```bash
# 1. Start Ledgerline with its test hooks on (in the Bank-automation-test-bench folder)
DEMO_BANK_TEST_HOOKS=true npm start

# 2. Run everything (in this folder)
mvn verify

# Only some of it
mvn test -Dtest=AuthorizationTest
mvn verify -Dgroups='smoke|unit' -Dcucumber.filter.tags='@smoke and not @quarantine'   # the fast subset PRs run
mvn test -Dgroups=security            # by area: rules, security, integrity, contract, abuse, input-validation, performance
mvn test -Dgroups=unit                # just the framework's unit tests, no server needed
mvn test -Dtest=RunCucumberTest       # just the Cucumber scenarios

# Against another host
LEDGERLINE_BASE_URL=http://localhost:4000 mvn verify

# UI suite (Selenium + TestNG)
mvn -f ui-tests/pom.xml verify                         # all of it, headless Chrome, 4 in parallel
mvn -f ui-tests/pom.xml verify -Dsuite=testng-smoke    # smoke group only (what PRs run)
mvn -f ui-tests/pom.xml verify -Dheadless=false        # watch the browsers
mvn -f ui-tests/pom.xml verify -Dbrowser=firefox       # chrome, firefox or edge
```

Reports land in `target/`: `cucumber-report.html` (open it in a browser), `cucumber.json`, and JUnit XML in `surefire-reports/`. The UI suite writes to `ui-tests/target/`, with screenshots of any failure in `screenshots/`.

## CI

`.github/workflows/api-tests.yml` checks out this repo and Ledgerline, starts Ledgerline, and runs `mvn verify` on Temurin 17 (smoke and unit tests on pull requests, everything elsewhere). A second job does the same for the UI suite in headless Chrome, against its own Ledgerline, in parallel. Failures show up as annotations on the run and the PR (file, line and assertion message), a results table goes in the job summary, and the reports are uploaded as artifacts. On `main` (pushes and nightly), the `pages` job publishes the [latest report](https://abravebean.github.io/ledgerline-api-tests/) to GitHub Pages, failed runs included.

Failed tests are never retried automatically, and dependencies are kept current by Dependabot (Maven and GitHub Actions, weekly, related libraries grouped into one PR). Dependabot PRs always run the full suite.

### Which Ledgerline version is tested

Ledgerline is **pinned to a commit** in [`.github/ledgerline.ref`](.github/ledgerline.ref), so a push to the Ledgerline repo can't turn this repo's build red. Pushes, pull requests and the nightly run all use the pin (a manual run can override it with the `ledgerline_ref` input). The commit under test is printed in each run's summary.

A separate **canary** workflow ([`canary.yml`](.github/workflows/canary.yml)) runs the full suite nightly against Ledgerline `main`. It doesn't run on pull requests and isn't a required check, so a red canary never blocks a merge here. It tells you either that Ledgerline changed something the tests rely on, or that the pin is simply behind.

To move the pin:

```bash
.github/scripts/bump-ledgerline.sh            # latest Ledgerline main
.github/scripts/bump-ledgerline.sh <tag|sha>  # a specific tag or commit
git switch -c bump-ledgerline && git commit -am "Bump Ledgerline to <sha>"   # push and open a PR: its CI tests the new pin
```

## More

- [docs/FLAKY_TESTS.md](docs/FLAKY_TESTS.md): the flaky-test policy (no automatic retries; quarantine only with an issue) and the Ledgerline defects these tests found
- [docs/INTERVIEW.md](docs/INTERVIEW.md): notes on the design decisions, written as interview questions and answers

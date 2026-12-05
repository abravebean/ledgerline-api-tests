# Ledgerline API Tests (Java · REST Assured · Cucumber)

[![API tests](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/api-tests.yml/badge.svg?branch=main)](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/api-tests.yml?query=branch%3Amain)
[![Canary: Ledgerline main](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/canary.yml/badge.svg)](https://github.com/abravebean/ledgerline-api-tests/actions/workflows/canary.yml)
[![Mutation score](https://img.shields.io/endpoint?url=https%3A%2F%2Fabravebean.github.io%2Fledgerline-api-tests%2Fbadges%2Fmutation.json)](https://abravebean.github.io/ledgerline-api-tests/mutation/)
[![Test report](https://img.shields.io/badge/report-latest-blue)](https://abravebean.github.io/ledgerline-api-tests/)

**Latest test report:** <https://abravebean.github.io/ledgerline-api-tests/> (results by class, the Cucumber report, and the mutation report; updated on every push to `main` and nightly).

API test automation in **Java 17** for **Ledgerline**, the fictional demo bank in my [Bank Automation Test Bench](https://github.com/abravebean/Bank-automation-test-bench) portfolio project. It covers the same banking risks as the TypeScript suite over there, written in the stack most bank QA teams use: **Maven, JUnit 5, REST Assured, Cucumber (BDD) and AssertJ**.

Every push, pull request and nightly run in GitHub Actions starts a fresh Ledgerline server and runs the whole suite against it.

> Ledgerline is a demo bank I built for testing. Nothing here touches a real bank.

## What it tests

| Area | Examples | Where |
|---|---|---|
| **Boundary values** | $0.00, $0.01, one cent under, at and over the balance, 3 decimal places, `1e2`, empty | `TransferAmountBoundaryTest` (`@ParameterizedTest` table), `transfers.feature` (Scenario Outline) |
| **Business rules** | $2,500.00 daily limit, same-account transfers refused, history running balances add up | `BusinessRulesTest`, `transfers.feature` |
| **Authorization (OWASP A01)** | A customer can't read or move another customer's money (IDOR returns 404, not 403); every route needs a session | `AuthorizationTest`, `security.feature` |
| **Sign-in security (OWASP A07)** | Lockout after 3 failures, same response for real and fake usernames, `HttpOnly` + `SameSite=Strict` cookie, sign-out kills the session server-side | `SignInSecurityTest`, `security.feature` |
| **Double spending (CWE-362)** | `Idempotency-Key` replay moves money once; 20 simultaneous $100 transfers from $1,000: exactly 10 succeed and the balance never goes negative | `IdempotencyAndConcurrencyTest` |
| **API contracts** | Responses validated against JSON Schemas (masked account numbers, integer cents, money format) | `ContractTest`, `src/test/resources/schemas/` |
| **Mass assignment (OWASP API3)** | Extra fields (`amountCents`, `owner`, `id`, `reference`, `role`, a chosen username) are ignored; a duplicated JSON key can't swap in someone else's account | `MassAssignmentTest` |
| **Negative amounts** | `-20` as a JSON number, `-0.01`, `−5.00` (Unicode minus), `(5.00)`, `+5.00`; negative or fractional opening balances | `NegativeAmountTest` |
| **Lockout and rate limiting** | A success resets the failure count; 30 parallel guesses still get only 2 tries; one locked username doesn't lock another | `LockoutAndRateLimitTest` |
| **Oversized, malformed and odd input** | 20 kB body is 413; malformed JSON, `null`, `[]` and `text/plain` are 400 with no money moved; fullwidth, Arabic-Indic and zero-width digits refused; emoji, bidi controls and NUL in a memo stored exactly; look-alike usernames don't sign in | `InputAbuseTest` |
| **Response time** | Median of 5 calls to sign-in, accounts, history and transfer within a budget (1000 ms by default) | `ResponseTimeTest` |

Three tests describe behaviour Ledgerline doesn't have yet (HTML stack traces on parser errors, a memo cut in the middle of an emoji, no per-client rate limit on sign-in). They're `@Disabled` with the reason, so they show as skipped in every report; [docs/FLAKY_TESTS.md](docs/FLAKY_TESTS.md#known-defects) lists the fix each needs in Ledgerline.

## How it's built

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
mvn verify -Dgroups='smoke|unit' -Dcucumber.filter.tags=@smoke   # the fast subset pull requests run
mvn test -Dgroups=security            # by area: rules, security, integrity, contract, abuse, input-validation, performance
mvn test -Dgroups=unit                # just the framework's unit tests, no server needed
mvn test -Dtest=RunCucumberTest       # just the Cucumber scenarios

# Against another host
LEDGERLINE_BASE_URL=http://localhost:4000 mvn verify
```

Reports land in `target/`: `cucumber-report.html` (open it in a browser), `cucumber.json`, and JUnit XML in `surefire-reports/`.

## CI

`.github/workflows/api-tests.yml` checks out this repo and Ledgerline, starts Ledgerline, and runs `mvn verify` on Temurin 17. Failures show up as annotations on the run and the PR (file, line and assertion message), a results table goes in the job summary, and the reports are uploaded as artifacts. On `main` (pushes and nightly), the `pages` job publishes the [latest report](https://abravebean.github.io/ledgerline-api-tests/) to GitHub Pages, failed runs included.

### Which Ledgerline version is tested

Ledgerline is **pinned to a commit** in [`.github/ledgerline.ref`](.github/ledgerline.ref), so a push to the Ledgerline repo can't turn this repo's build red. Pushes, pull requests and the nightly run all use the pin (a manual run can override it with the `ledgerline_ref` input). The commit under test is printed in each run's summary.

A separate **canary** workflow ([`canary.yml`](.github/workflows/canary.yml)) runs the full suite nightly against Ledgerline `main`. It doesn't run on pull requests and isn't a required check, so a red canary never blocks a merge here. It tells you either that Ledgerline changed something the tests rely on, or that the pin is simply behind.

To move the pin:

```bash
.github/scripts/bump-ledgerline.sh            # latest Ledgerline main
.github/scripts/bump-ledgerline.sh <tag|sha>  # a specific tag or commit
git commit -am "Bump Ledgerline to <sha>" && git push   # then open a PR; its CI tests the new pin
```

## Talking about it in an interview

**The 30-second version:** "My main portfolio project is a demo bank with a TypeScript and Playwright test suite. Bank QA teams mostly work in Java, so I wrote a second suite for the same API in Java with REST Assured, JUnit 5 and Cucumber. It covers boundary values, the daily limit, IDOR, lockout, idempotency and a 20-thread race condition test, plus JSON Schema contract tests. It runs on every push and nightly in GitHub Actions against a fresh copy of the bank."

Questions you might get:

- **Why REST Assured?** It's the standard Java library for API tests: given/when/then syntax, built-in JSON path and schema validation, and it plugs into JUnit. I wrapped it in a small `BankClient` so the tests read like the business rule, not like HTTP plumbing.
- **Why both JUnit and Cucumber?** Cucumber scenarios are the readable acceptance criteria a product owner can review. The edge cases (big boundary tables, concurrency, cookie flags) are clearer and faster as plain JUnit tests. Use each where it's strongest.
- **How do you keep tests independent?** Each test creates its own customer through a test-only API, so there's no shared data and no cleanup to forget. That's also what makes parallel runs safe.
- **How do you test a race condition?** Twenty threads wait on a `CountDownLatch`, all fire a $100 transfer from a $1,000 account at the same moment, and the test asserts exactly 10 got 201, 10 got 422, and the balance ended at exactly $0.00.
- **Why does the IDOR test expect 404 and not 403?** A 403 confirms the account exists. Returning 404 for someone else's account gives an attacker nothing to enumerate.
- **Why integer cents?** `0.1 + 0.2` isn't `0.3` in floating point. Banks store minor units, so the tests compare cents as `long` and convert with `BigDecimal`.

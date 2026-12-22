# Diffusion

An Android note app that has to feel perfect, not good enough. Kotlin, Jetpack Compose, JGit.
Notes are plain files in a real git repository.
Read `docs/architecture.md` before you write code: it holds the goal, the decisions and the traps.
If a rule here fights the task, say so and get sign-off before breaking it.

## Checks

`nix develop` (or direnv) provides the jdk, the Android SDK and just.

```bash
just check                                               # what CI runs
./gradlew testDebugUnitTest --tests '*RepoSyncTest*'     # one test class
./gradlew :app:generateBaselineProfile                   # emulator only, unplug the phone: see Build in docs/architecture.md
```

Compiler and lint warnings fail the build. Fix the cause; an exception is scoped to its one place.

## Decisions

- A decision the owner states goes into `docs/architecture.md` with the change. Nobody reverses it without asking.
- When a decision changes, rewrite its text. Never append the new state.

## Data

- A note is never lost: not by a crash, a failed sync, a conflict or leaving the app. A change to writing, syncing, moving or deleting names in the PR what happens when it is interrupted halfway.
- Keys, passphrases, remote urls and note contents never reach a log, an issue or a test.

## Performance

- Measure on a real phone with the nightly build. Emulator and debug numbers prove nothing.
- A change to a list, gesture, animation, app start, search or the editor names its numbers before and after in the PR, or says that nobody measured.
- A slower number needs a reason and sign-off.
- No file, git or parsing work on the main thread.
- Read state that changes every frame in the layout or draw phase, never in composition.
- No animation runs while nobody sees it.

## Code

- Most result with the least code. Prefer deletion over addition; fix the root cause.
- Flat call hierarchy. No wrappers with one caller, no layers for hypothetical needs.
- One decision in one place.
- Decisions are pure functions; I/O sits at the edges and the UI only renders. To test logic inside a stateful class, lift the decision out into a function.
- Let types be inferred; annotate boundaries.
- Every way in has a way out: open needs close, hide needs show.
- A failed or hanging request never blocks the next one, and the user sees a clear error.
- Check library APIs against the installed version, not from memory.
- No comments unless the code would confuse someone without one. No dead or commented-out code.

## Tests

- Test what can break: parsing, logic, state, persistence, races. Not what types guarantee, copy text or wiring.
- Test once, at the lowest layer that sees the fault. A logic bug gets a failing test first.
- Git is tested against real temporary repositories (`GitFixture`), never against a network.
- No sleeps or retries; wait for the state.

## Workflow

- Work is an issue. `later` names a condition inside the project, `blocked` waits on something outside. `size:*` is an estimate on issues; CI sets it on PRs.
- Each issue gets its own branch and worktree. Code reaches `main` through a PR with `Closes #<n>`, squash merged once CI is green.
- Branch off `origin/main`, never stack on another open PR. Before opening one, `git diff --stat origin/main...HEAD` lists only files the issue needs.
- Docs and agent rules may go to `main` directly.
- Commit subject: lowercase `area: what it does`.
- A release is a tag `vX.Y.Z` on `main`; `release.yml` sets the version from it.

## Language

Code, commits, issues and docs in English. `res/values/` is the only string source, without `values-*` directories. Numbers as digits.
Keep docs short: only what the code cannot show.
Images: `*.png` and `*.zip` go through git LFS.

# Architecture

## Goal

Notes that are simply there: the app starts at once, a list never stutters, a keystroke is never lost, and a sync never destroys a note.

## Scope

- One stream of entries that syncs through a git repository over ssh, with a basic Markdown editor for the long ones. The reasons are in the [README](../README.md#goals--non-goals).
- There is no file browser: what a folder or a file name would say is a tag or the text of the entry.
- No native code: JGit with jsch, and bouncycastle because Android has no ed25519 in its JCA. Unit tests on the jdk stay green without it.

## Layers

```
Compose UI (ui/screen/**)  ->  ViewModels (ui/viewmodel/**)
        -> RepoManager (which repositories there are, which one is shown)
             -> RepoSession  (one repository, one of each of the below)
                  -> StorageManager (single write path: filesystem + index + git)
                       -> FileSystem (data/platform) -> real files in the repo
                       -> NoteIndex (data/index)     -> the repository in memory
                       -> RepoSync                   -> commit, fetch, merge, push, sync state
                       -> GitManager                 -> manager/git -> JGit
```

- `MyApp.appModule` is a hand-rolled service locator. New singletons go there. No DI framework.
- `manager/` never reaches for `MyApp`: it takes a `RepoEnvironment`, so `RepoSyncTest` runs a whole sync on the jdk.
- Writes to storage or git run in `AppModule.appScope`, not `viewModelScope`.

## Repositories

- A repository is a `RepoConfig` in `RepoStore`, every field a DataStore preference keyed by its id.
  Its name is its folder (`repoNameOf`). Ssh keys live in `SshKeyStore`, shared between repositories.
- The private ssh key and its passphrase are sealed with a key from the Android Keystore (`KeyVault`).
  The ssh key itself cannot live there: JSch signs with it. `ssh_keys` is excluded from backups,
  as another device could not open it. A key that cannot be opened reads as empty; Regenerate replaces it.
- Every repository is opened; only the shown one reads its working tree (`showsItsNotes`).
- `RepoManager.active` is never null; `RepoSession.none` stands in.
- `Destination.App` carries the repository id, so switching gives a new `ViewModelStore`.
- Removing a repository never touches its folder. Its key is removed only when no remaining
  repository uses it and at least one repository remains (`RepoManager.pruneKey`).
- The setup works on `RepoManager.draft` and only `adopt`s it when it succeeds.

## Note index

- The files are the only source of truth. `NoteIndex.rebuild` reads the working tree at start,
  after a pull and from the reload row in the settings of the repository. No database, no text held in memory.
- Files above `LIMIT_FILE_SIZE` (2 MB) are listed but not searched or opened.
- `IndexState` is an immutable snapshot.
- Files are read side by side: one after the other takes 5 s for 2000 notes on a Galaxy A71, 64 at once 0.7 s.
- Only `StorageManager` mutates the index, under its `Mutex`. It writes files first, index second.
  A note is written to `.git/diffusion-write` and moved over the old one, so a crash leaves the old text or the new one.
  `GitManager` holds a second `Mutex` around every JGit call, and another around fetch and push,
  so notes are written while a sync waits for the network. `mergeFetched` commits those first.
- A note's date is its file mtime. `applyCommitTimestamps` stamps files after clone and pull
  (only what the pull wrote) and writes the new times into the git index too.

## Stream

- One file per message, named by the second it was sent. An entry stands where it was first written and never moves:
  at the date in its file name, else at the commit that added it, never at its mtime.
  A file that is not committed yet uses its mtime until the app starts again.
- The tag of an entry is its folder, for now. Only `tagOf` and `tagged` know that. A tag exists as long as an entry has it.
- The tags lie above the notes, the one used last first. A chosen one narrows the notes, tasks and long notes, and what is written gets it.
  A wheel chooses the tag. A long press on a tag, or its pencil in the wheel, renames, colours, merges or removes it.
- The swipe is that of the thread list of T3 Code, in the colour of the tag: a short one stays open with 2 buttons, a long one runs the first.
  Unlike there, that one is a ring that fills up while pulling on. Its middle stays empty.
- A new tag moves the file, one rename per entry. Renaming a tag to an existing one merges them.
  Interrupted halfway, some entries keep the old tag and nothing is lost; a note never replaces another one of the same name.
- A task is a front matter head with `task: open` or `task: done`, and `due: 2026-12-23` or `due: 2026-12-23 10:00`.
  A reply has `re: <file name>` in the same head. Only files that need a head have one.
  Lines the app does not know are kept, and such a head stays visible;
  only a head it understands completely is hidden, also in the card.
- A reply names the file without its folder, so it survives a new tag. It is written with the message in one file,
  so an interruption never leaves half a link. If the other entry is gone, the line stays in the file and nothing is shown.
- A link in the text is `[[file name|label]]`, also without the folder. The app only takes it for one with an extension and a label,
  so `[[ -f x ]]` in a note stays what it is. The label is what the other entry was called when it was linked and never changes.
  Without its entry a link is shown as plain text and stays in the file. Links count in both directions, also far down in a long note:
  that is why a note longer than what the stream shows is read whole once.
- Dates and tags inside a link belong to the other entry and are ignored.
- The stream renders the start of a note with the same `Marked` as the card, once while it is read, and searches what it shows: the address behind the name of a web link is not found.
  All headings have one size there, and a titled note has no blank lines.
- A box in the stream is ticked where it is, without opening the note. The file finds it by its number, so what the stream reads of a file and `withBox` have to start at the same letter.
- A date in the text is offered, never applied. The due date of an open task moves only when the date in the text itself changed,
  so a corrected typo does not overwrite a date picked by hand.
- Ticking off or dating rewrites the one file like any edit, through `startWrite`.
- `NoteIndex` holds the first 2000 bytes of every note, read newest first. They outlive the activity, so the stream is complete
  at once after a rotation; a saved scroll position only counts within the process, because a new one shows a part first.
- What comes and goes above the input field (offers, to-dos, long notes) and the undo at the top lie on top of the list and never change its height, so the list does not hop.
- A long note is one with a title. Its button shows only those, and what is sent meanwhile gets its first line as the title.
- The stream is the start, so nothing in its top bar leads back; a place a link led to is left with the back of the system.
- Dates and pickers are English like the texts, with the order and the first day of the week of the region of the phone.
  Speech is recognised in the language of the phone.
- Search in the stream: `#` tag, `!` kind, `:` date. The same sign widens, different ones and words narrow.
  Only filters that still leave an entry are offered. A space or the search key picks the one that was typed, if only 1 fits.
  Words are looked up in those 2000 bytes first, then in the whole of longer notes, so hits can still arrive above.
- Only if no entry holds all words within the filters, those with the most words count, each with up to 1 typo from 4 letters on.
  A typo is only looked for at the start of a word, else short words fit everywhere. Marked is what stands in the text, not what was typed.
- Undated files appear only once git said when they came, so nothing jumps.
- The half-written message lives in `.git/diffusion-draft`, so it is neither synced nor backed up.
  A sent text stays in it until its file is written: an interruption can leave a message twice, never lose it.
- Files that go with a message are named in its head, `files: a.jpg, b.pdf`, and lie next to it under the same second.
  Without a text each file is an entry of its own, and so is a file nobody names any more. A new tag and deleting take the files along.
- What is attached to the draft lies in `.git/diffusion-attached`. The folder is the state, so attachments outlive the process.
  Sending moves the files out first and writes the text last: interrupted halfway, they are entries of their own
  and the text is still in the draft. A copy that did not finish is never attached.
- Voice messages are recorded as Ogg/Opus into `.git/diffusion-taking`: Ogg plays up to where it ends,
  an MP4 that was never closed is lost. A call, leaving the app or its end stops a recording and attaches what there is.
- Whatever is shared into the app goes into the draft and is never sent by itself. Shared uris are read with the rights of the app,
  so only `content:` uris of other apps are taken; otherwise an app could have our private files copied into the repository.
- The camera writes into `.git/diffusion-taking`. A photo in there is attached when the camera returns or, if the process ended, at the next start.
- What photos and recordings say is found by the search, and only there is it shown. The phone recognises it by itself, nothing is sent away.
  - It lies in `.git/diffusion-recognised`, not in the repository: every phone can find it out again, and it would be a file nobody wrote.
    Interrupted halfway, the file is recognised again.
  - Recordings go to Google's speech service by its name, never to the one set in the system, which may send them away.
    Android has no other one that takes a file. It needs Android 13 and the microphone permission, although no microphone is used.
  - That service fails when sound comes too fast, so a recording takes a quarter of its length, and only the first 10 minutes are heard.
  - A new file is only started while the app is seen. One that was started is finished after leaving, else a long recording would start over each time.
  - Photos are read by ML Kit with the model of the Play services, so no native code comes along. Its telemetry is removed in the manifest.
- Photos are kept as they are, not made smaller. Previews are decoded in the size they are shown in and never written to the disk.
- An attachment may have 100 MB. GitHub refuses larger files, and then no note could be pushed any more.
- `MainActivity` is `singleTask`: 2 activities would write the same draft.
- Merging writes the texts into the oldest entry, points the links of all other entries at it and removes the rest last.
  Interrupted halfway, a text is there twice, never missing. The result is a task if one of them was open, with the earliest due date.
- What the stream deletes goes to `.git/diffusion-bin` by rename and stays there until the next deletion or merge.
  That is why the stream does not ask first. The undo is offered for 3 seconds at the top, a shrinking line shows the time left.
  Android makes it longer for who asked for that, and it stands still while a card is open.
- Undoing a merge leaves a file alone that was changed in between, so nothing typed since is lost.
- A tapped entry opens in a card to be read: the keyboard is open, but the field takes no input until the text is tapped.
  It keeps the focus for that; a read-only field would close the keyboard.

## Reminders

- A task with a due date reminds on the day before, at 18:00, and 1 hour before a time. Both can be moved or switched off.
- The due tasks of every repository are stored next to its settings (`repo.<id>.reminders`), so an alarm or a restart of the phone reads no notes.
  They are replaced only after everything was read: a list from half of the notes would drop reminders.
  A task that a sync brings, or another app writes, is known once the app has read it.
- There is 1 alarm, for the next reminder. When it goes off, everything since the last look is shown unless it is over by then,
  so a reminder missed while the phone was off comes late instead of never.
- Everything that moves a reminder goes through `Reminders.update`, which first shows what was due under the old plan.
  So a new task or a changed setting never reminds of a moment that has passed.
- A notification goes away with its reminder: task done, due date moved, note deleted. A new tag keeps it, as the file name stays.
- Android deletes the alarm when the app is force-stopped. It is back once the app is opened.

## Sync

- Writing and syncing are separate. `RepoSync` is the only thing that commits, pulls and pushes.
- Automatic sync on open, on coming back, on leaving (`syncAllQuietly`) and 10 seconds after the last write,
  because Android may freeze the app as soon as it is left. It skips uninitialised repos,
  joins `StorageManager.lastWrite` first (every note write goes through `startWrite`),
  waits for a validated network, retries a `NetworkUnreachable` once, and stays quiet on failure.
  With `syncOnlyOnWifi` it treats a metered network as offline; the cloud button ignores that setting.
- A connection costs more than all the rest, so a commit is pushed without a fetch first: the remote only takes it if it has nothing new.
  Otherwise fetch, merge and push follow. Merging and reading the notes again are left out if nothing came.
- `refreshLocalChanges()` runs before `SyncState.Ok` is emitted.
- `push` throws for every `RemoteRefUpdate` that is not `OK` or `UP_TO_DATE`.
- A sync may change the note that is open. `updateNote` gets the text the editor started from and merges both
  (`mergeTexts`, by line, conflict markers as in a sync) under the lock; the editor takes the result over at the caret.
  A finished read of the repository does the same for a note nobody typed in.
- An empty repository is valid: no assumed `main`, no assumed commit.
- A commit always has an author: `GitAuthor.orFallback` in `setIdent`.
- Merge uses `setCommit(false)`; a conflict throws `MergeConflictException` and is written into the notes.
  `commitAll` refuses while a conflicted path still has `<<<<<<<` or `>>>>>>>` at a line start (never check `=======`).

## Git layer (`manager/git/`)

- Every function takes the `Git` it works on; tests run against real temp repositories (`GitFixture`).
- `GitEnvironment.install(filesDir)` must run before the first JGit call.
- Opening a repository removes git's `*.lock` files that are older than the app's process: Android can end the app at any time,
  and a lock that stays blocks every later commit. The app assumes no other program works in the repository while it starts.
- Ssh only. One `JSch` with the configured key. Host keys pinned on first use in
  `.ssh/pinned_hosts` as `host type sha256hex`; the type is required.
- The ssh user comes from the remote url, default `git`.
- Staging is two `add` calls; the second (`setUpdate(true)`) records deletions.
- `remoteUrl` is written into the repository as well (`GitManager.setRemoteUrl`).

## Files and notes

- Note extensions: `app/src/main/resources/supported_extensions/{text,markdown}.txt`
  (`just sort-supported-extension`). No extension is text. Other files open via `FileProvider`.
  Hidden files and symlinks are skipped.
- Android filenames are case-insensitive.

## Editor

- No save button: `TextVM` saves after a pause in typing, on leave, `ON_STOP` and `onCleared`.
- List continuation follows only what somebody types, never an edit of the app. `MarkdownEditingTest` pins it. Change the test first.
- There is no switch between reading and writing: Markdown is typed as it is and seen rendered as soon as the caret is in another line.
  The large editor is the card on the whole screen, so what belongs to an entry is on top in both.
- The field is Android's `EditText` inside Compose (`NoteEditText`), because it breaks and draws only the lines that changed. A Compose text field does so with the whole text on every key.
- `Marked` says what a text looks like, `spansOf` shows it. The text in the field is the text of the file: a sign is only drawn as something else, so copying, offsets and undo need no exception.
- A key reads and marks only the blocks it touches (`changedBlocks`). `MarkedTest` pins that this gives the same as reading the whole text.
- Android breaks the lines again for each span that is pushed on by a letter in front of it. `NoteText` keeps this away from the layout by the name of a hidden class.
  If Android renames that class, typing in a long note is slow again but still right.
- Whoever opens a note reads it first: the field has the focus and the keyboard, but no caret and takes no input until the text was tapped.
- A table wider than 40 letters is not lined up, as a line of the field cannot scroll sideways.

## Navigation & UI

- Own navigation (`ui/navigation/NavHost.kt`): one `ViewModelStore` and `SaveableStateProvider`
  per entry, cleared only once the destination is off the backstack and off screen, never by a rotation.
- The `BackHandler` must be off when there is nothing to pop. The last composed back handler wins.
- A destination is saved and restored with the activity, so it holds a path, never a note:
  the content would be old after the first key, and too large for the 1 MB Android allows.
- Transitions are written out without `SizeTransform`.
- The start destination is held in `remember`, never `rememberSaveable`. `tryInit` returns
  early when the repository is already open.
- `SetupViewModel.openRepo` must reset `InitState` on every exit path.
- A repository already on the device ends the setup in one sync (commit, pull, push).
- The clone in `GenerateNewSshKeysScreen` is enabled only after the key was copied.
- A missing storage permission goes to `Destination.MissingPermission`, not the setup.
- Theme: light or dark only, no dynamic colour, the colours follow T3 Code: neutral greys and 1 blue. Write out the `surfaceContainer*` family.
- Only tags are coloured. `TagTone` sets lightness and chroma in oklch, so every hue is equally readable; text keeps a contrast of 4.5.
- The hue of a tag is kept per repository on this device only. A new tag gets the least used hue, and one that is gone keeps its own, as an undo can bring it back.
- In list rows compose nothing invisible; collect fast `StateFlow`s where they are used.
- `SimpleIcon` has no default `contentDescription`; `null` only for decorative icons.

## Build

- `debug` (`.debug`) and `nightly` (`.nightly`, shrunk like the release) are signed with the committed `nightly-signing-key.jks`, so they install over each other on every machine. `release` stays unsigned unless the key is passed in, as `release.yml` does.
- `assembleNightly` belongs to the checks because only R8 shows whether JGit and jsch survive it. Both load classes by name, so `proguard-rules.pro` keeps all of them.
- `:baselineprofile` must declare the app's build types, including `nightly`.
- The baseline profile is committed in `app/src/main/generated/baselineProfiles/`, so release and nightly share it. `generateBaselineProfile` runs on every connected device and installs the release id over what is there: connect only the emulator, set up a repository with notes in that app first. Gradle uninstalls it after the release recording, so the nightly one finds an empty app and fails; leave it out with `-x :baselineprofile:connectedNonMinifiedNightlyAndroidTest -x :baselineprofile:collectNonMinifiedNightlyBaselineProfile`.
- The launcher icon is `assets/app_icon.svg`; changing it means redrawing `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` and all `mipmap-*` webp files.
- Unit tests run with `isReturnDefaultValues`, so `android.util.Log` does not throw.

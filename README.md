<div align="center">

<h1>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="assets/logo_wide_dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="assets/logo_wide_light.svg">
  <img alt="Diffusion" width="50%" src="assets/logo_wide_light.svg">
</picture>
</h1>

</div>

<div align="center">
  <img alt="The stream of entries" src="./images/stream.jpg" width="30%">
  <img alt="An entry opened for reading" src="./images/card.jpg" width="30%">
  <img alt="A long note in the large editor" src="./images/editor.jpg" width="30%">
</div>

Diffusion is an Android app primarily designed for taking notes and syncing them between devices using a Git repository.

## Download

[GitHub Releases](https://github.com/LeonhardWeiler/diffusion/releases/latest)

[Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.leonhardweiler.diffusion%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FLeonhardWeiler%2Fdiffusion%22%2C%22author%22%3A%22LeonhardWeiler%22%2C%22name%22%3A%22Diffusion%22%2C%22preferredApkIndex%22%3A0%7D)

## Android signing certificate SHA-256:

6C:ED:08:C2:D0:4F:89:95:47:B5:9B:13:2D:D7:05:7B:E4:00:78:2C:70:D6:28:3C:B5:BD:2A:FA:3D:B7:6E:8B

Version 1.0 was signed with another key, which is lost. Uninstall it before installing a newer version; the notes stay, but settings and ssh keys have to be set up again.

## Why

Other similar apps, such as [gittasks](https://github.com/christianjann/gittasks) and [gitnote](https://github.com/wiiznokes/gitnote) (which this project is forked from), already exist. However, they did not fully meet my needs, especially when it came to simplicity and performance. Rather than contributing upstream, I decided to fork GitNote because I wanted to build the app I envisioned as quickly as possible.

## Goals & Non-goals

The primary goal of this project is to write something down as fast as in a chat with yourself, and to keep it as plain files in a Git repository, synced using SSH keys. The editor is by far the largest part of the project, and it may eventually become a separate component or even be removed. The goal is not to support as many file types as possible, but to provide the functionality that a note-syncing app actually needs.

## Functionality

To add a repository to Diffusion, you can either clone a repository or open an existing one. You will need to add the generated SSH key as a deploy key on your Git hosting service of choice.

Diffusion holds as many repositories as you set up. They are listed under **Settings → Repositories**, each with its own cloud button — tapping it syncs that repository, and a dot on it means that repository has changes the remote has not seen. The gear beside a repository leads to everything that belongs to it alone: its commit author, its remote, the SSH key it uses (with buttons to copy or replace it), where its folder is, and whether it syncs on its own. The plus under the list adds another one.

The app opens in a stream of everything you wrote, the newest at the bottom. Each message becomes a file of its own, so you never have to name or file anything. An entry stays where it was first written, also when you change it later: at the date in its file name, or else on the day the file was added to the repository.

The folder of a note is its tag. Type `#` while writing to pick one or make a new one. Swipe an entry to the left to change or remove its tag; there you can also rename the tag for all its entries, and giving it the name of another tag merges the two.

Swipe an entry to the right to reply to it: what you send next belongs to it and shows its first line above the text. Tapping that line goes to the entry, back returns. "2 linked" on an entry shows everything that belongs together, and what you write there belongs to it too. The cross beside the line in an opened entry removes the link, not the entry.

Type `@` and a few letters to link to another entry in the middle of a text. `@` alone offers entries that resemble what you wrote. Tapping a link goes to the entry; in an opened entry that works until you tap the text to write. A link keeps its words when the other entry changes, and becomes plain text when that entry is gone.

Swipe an entry far to the right to make it a task, and again to make it a plain note. A date or time in your text, such as "tomorrow at 10:00" or "23.12.", never makes a task by itself: the app offers it while you write, and one tap accepts. Tap the date of a task to change or remove it. If you later change the date in the text, the task follows. The button above the message field shows only the open tasks, the most urgent at the bottom; what you send there becomes a task.

A task with a date reminds you at 18:00 the day before, and with a time also 1 hour before. Tapping the notification goes to the task. **Settings → Reminders** changes or switches off both.

Tapping an entry opens it for reading. Tap the text to change it, or the arrows for the whole screen. A message you have not sent yet is still there when you come back.

Hold an entry to select it, then tap others to add them. Merging puts them all into the oldest one, in the order they were written, and links to the others lead there. Selected entries can also be tagged, made tasks, copied, shared or deleted together. Swiping an entry far to the left deletes it. Nothing asks before it deletes: "Undo" stays above the message field until you change something else.

The magnifier searches the stream. Type words, or start with a sign and pick what is offered: `#` for a tag, `!` for a kind (photo, audio, long, short, open, closed) and `:` for a date, where `:24.12` finds a single day. 2 tags show entries of either; a tag and a date show only what fits both. Backspace removes what was picked last.

The search also finds what is said in voice messages and written in photos. The phone recognises that by itself while the app is open; no photo or recording is sent anywhere. This needs the Google Play services, and for voice messages also Android 13, the microphone permission and the phone set to the language you speak. A missing language is downloaded once on Wi-Fi. Not every word is understood, and only the first 10 minutes of a recording are heard.

If nothing fits exactly, the closest entries are shown: with 1 typo per word, or without all of the words. A tapped result opens at the first hit.

The app always shows exactly one repository. Tapping another one under **Settings → Repositories** switches to it. Closing a repository only makes Diffusion forget where it is; the folder and its notes stay untouched.

SSH keys are kept apart from the repositories, because two repositories on the same host usually share one deploy key. When you set up a repository, every key already on the device is offered, named by its `SHA256:` fingerprint — the same one your Git host shows next to a deploy key. A key is dropped once no repository uses it anymore, unless you have no repositories left at all, so that setting one up again does not cost you another deploy key.

Notes are written directly to the repository as you type, so there is no save button.

Type Markdown as it is. It looks like it should as soon as you go to another line, and the line you are in shows its signs again. Boxes can be ticked and links opened without writing first.

Nothing is committed until a sync is performed. A sync commits all changes, pulls from the remote, and pushes local commits in a single step. Commit messages are automatically generated from the affected notes, for example:

```
[fresh.md] added, [kept.md] changed, [gone.md] deleted
```

The cloud button at the top starts a sync at any time. A dot on the button indicates that there are local changes that have not yet been pushed to the remote.

By default, the app also syncs automatically when it is opened and when it is closed — every repository that has this enabled, not only the one you are looking at. This behavior can be disabled per repository under **Settings → Repositories → (gear)** if you prefer to sync only manually.

## Current limitations

- A repository must be stored on shared internal storage. Repositories on SD cards or USB drives cannot be used because Git cannot be pointed to them through Android's storage APIs. The app's private storage is also not supported because other apps would not be able to access the repository there.
- Android uses a case-insensitive file system, so if your repository contains both a folder named `A` and another named `a`, only one of them will be visible.
- Notes larger than 2 MB are shown but cannot be opened in the editor, and their contents are not included in search results. Files that large are intentionally not loaded into memory. You should use another editor for them.
- Only the repository you are looking at is held in memory. Switching to another one reads its files first, which for a very large repository is a short wait.
- The stream is rebuilt from the repository every time the app starts. For very large repositories, this may result in a short delay before all notes appear. Nothing is cached between launches; the repository itself is always treated as the source of truth.
- Merge conflicts must be resolved manually. If the same note has been modified both locally and remotely, syncing stops and reports the affected files. Git conflict markers (`<<<<<<<`, `=======`, and `>>>>>>>`) are inserted into the note. Edit the file until only the version you want remains, then sync again to complete the merge. Until the conflict is resolved, syncing will not create any new commits, preventing conflict markers from accidentally being committed.

## Contributing

- [Issues](https://github.com/LeonhardWeiler/diffusion/issues): bugs, wishes and what comes next
- [Architecture](docs/architecture.md): the decisions and their reasons
- [Rules for contributors and agents](AGENTS.md)

## Credits

Diffusion is a fork of GitNote, originally created by [wiiznokes](https://github.com/wiiznokes). Everything up to the point of the fork is their work and remains under the same license. See [wiiznokes/gitnote](https://github.com/wiiznokes/gitnote) and the [LICENSE](./LICENSE) file for details.

## AI

This project uses Claude Opus 5 for most of its development. It allows me to work much faster and build the app I want. I still carefully review every code change and decide which features are implemented.

If you prefer software that is developed without the use of AI, another project may be a better fit for you. <3

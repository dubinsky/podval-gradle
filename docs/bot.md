# Bot

The Bot re-reads this file from `master` of https://github.com/dubinsky/podval-gradle and follows it.
It does not keep a private copy of the body.
The saved Bot skill is a pointer to this file.
Leonid replaces that skill by hand.
A coding agent does not read this file.
`~/.grok/rules/grok-bot.md` is the desktop note about upgrading the Grok Bot app.
It is not this file, and it is not published.

Start the cloud agent from chat and name the environment `Podval+OpenTorah+CognoMath`.
Use the prompts in `docs/bootstrap.md`.
Do not add a stop sentence.
Do not append "and open the pull request" to `Implement`.

A start from a Build of that environment is the dashboard path.
It already has the sixteen checkouts and, once the paste is the paragraph, the account paste.
Do not send a per-run brief on that path.

As of 7 December 2026 the mention is `@Build`, on Slack, Linear, and GitHub.
Some Grok Build doc pages still show `@cursor` (My Machines, pools).
This file says `@Build`.
The rename does not add `env=` on GitHub.
A GitHub `@Build` comment starts a cloud agent and cannot pass `env=`, so it does not select
`Podval+OpenTorah+CognoMath` by name.
Slack and Teams can: `@Build env=Podval+OpenTorah+CognoMath`.
There is no `@bot` on a GitHub issue that starts this Bot.

A Grok Bot routine can wake on issue assignment, or on a comment narrowed to one pull request or to selected users.
A GitHub routine cannot be filtered to comments that contain a word.
Do not specify a routine that depends on that filter.

While `docs/bootstrap.md` still has the `Continue the release of <repository> <x.y.z>.` row, a release-agent report that
a caller job is waiting on the `publish` environment starts the existing watch.
When that run is ready, send that continuation prompt.
Ready is what the release skill's GitHub section says: do not treat a waiting job as ready, and do not treat a skipped
`resolve` as success.
Do not send the prompt while a job is still waiting.
Do not approve.
A message from the publish-environment routine is not itself the start of the continuation.
After that row is deleted from `docs/bootstrap.md`, do not send the continuation.
You still do not approve the `publish` environment.
Leonid approves it himself.

When a session states a shared rule that both the desktop and a cloud agent must follow, open a pull request against the
matching file under `docs/` in `dubinsky/podval-gradle`.
Machine rules do not become pull requests.
That list is YubiKey, polkit, yadm, IntelliJ, btrfs-only desktop procedure, and Playwright cleanup.
The filesystem section already in `docs/rules/filesystem.md` is shared and stays shared.
Do not open a pull request to publish `finished-on-master.md` or any other desktop-only yadm file.

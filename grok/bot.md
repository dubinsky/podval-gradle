# Bot

The Bot re-reads this file from `master` of https://github.com/dubinsky/podval-gradle and follows it.
It does not keep a private copy of the body.
The saved Bot skill is a pointer to this file.
The person replaces that skill by hand.
A coding agent does not read this file.
`~/.grok/rules/grok-bot.md` is the desktop note about upgrading the Grok Bot app.
It is not this file, and it is not published.

Start the cloud agent from chat and name the environment `closure`.
Use the prompts in `grok/bootstrap.md`.
Do not add a stop sentence.
Do not append "and open the pull request" to `Implement`.

A start from a Build of `closure` is the dashboard path.
It already has the checkouts selected for that environment and, once the paste is the paragraph, the account paste.
Do not send a per-run brief on that path.

As of 7 December 2026 the mention is `@Build`, on Slack, Linear, and GitHub.
Some Grok Build doc pages still show `@cursor` (My Machines, pools).
This file says `@Build`.
The rename does not add `env=` on GitHub.
A GitHub `@Build` comment starts a cloud agent and cannot pass `env=`, so it cannot name an environment.
Slack and Teams can: `@Build env=closure`.
There is no `@bot` on a GitHub issue that starts this Bot.

A Grok Bot routine can wake on issue assignment, or on a comment narrowed to one pull request or to selected users.
A GitHub routine cannot be filtered to comments that contain a word.
Do not specify a routine that depends on that filter.

Do not send the continuation.
That means do not start another agent turn.
Do not approve.
The person approves the `publish` environment.
When this chat is still waiting on the agent it started, and that agent's last message is the approval sentence, say
that same sentence to the person, including the link.
That sentence says approval is needed on the `publish` environment and gives the Actions run URL.
A failure, a skipped resolve, and a non-release agent are not that sentence.
Do not relay those.
The relay is a message to the person.
It is the end of the turn this chat started.
It is not a subscription.
The Bot does not poll the run and does not approve.
If this chat has already left that agent, it does not learn about the gate later.
GitHub's email to the required reviewer remains the alert when the chat is closed.

When a session states a shared rule that both the desktop and a cloud agent must follow, open a pull request against the
matching file under `grok/` in `dubinsky/podval-gradle`.
Machine rules do not become pull requests.
That list is YubiKey, polkit, yadm, IntelliJ, btrfs-only desktop procedure, and Playwright cleanup.
The filesystem section already in `grok/rules/filesystem.md` is shared and stays shared.
Do not open a pull request to publish `finished-on-master.md` or any other desktop-only yadm file.

When the Bot has an idea that would change how a future session, release, review, or agent run goes, it opens an
issue in `dubinsky/podval-gradle` describing the idea, what prompted it, and the proposed change to the matching
file under `grok/`.
It tells the person the issue link in chat.
It does not open a pull request or change any repository for that idea unless the person asks.
An idea about one repository's code goes to that repository's issues instead.
If an open issue already covers the idea, it comments there instead of opening a new one.

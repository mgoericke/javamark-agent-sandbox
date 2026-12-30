# Keeping up with new sbx releases

The plugin and the web UI call the sbx command line and read its output. When Docker changes a command, a flag or
the `--json` output, they can break. The workflow [`sbx-watch.yml`](../.github/workflows/sbx-watch.yml) watches for
that and prepares the fix as a pull request.

## How it works

The sbx version this repository was last adapted to is in [`.github/sbx-version`](../.github/sbx-version).

Every day at 05:17 UTC (and on demand under **Actions → sbx watch → Run workflow**):

1. **check** asks [docker/sbx-releases](https://github.com/docker/sbx-releases/releases) for the latest stable
   release (pre-releases are ignored). If it is not newer than `.github/sbx-version`, or a PR for that version
   exists already (open, merged or closed), the run stops here.
2. **agent** downloads the Linux build of both versions and writes the `--help` text of every sbx command into a
   file ([`cli-help.sh`](../.github/sbx-watch/cli-help.sh)); only `--help` runs, no login and no sandbox.
   The script fails if it finds suspiciously few commands, so a changed help layout does not pass as "no changes".
   It diffs the two, collects Docker's release notes in between and hands both to
   [Claude Code](https://github.com/anthropics/claude-code-action) with the instructions in
   [`prompt.md`](../.github/sbx-watch/prompt.md). Claude adapts the plugin and the web UI and runs
   [`run-tests.sh`](../.github/sbx-watch/run-tests.sh) (the plugin and web UI builds and tests from CI) until they pass.
   This job only has a read-only token, so it cannot push anything.
3. **pr** applies Claude's changes (never anything under `.github/`) on the branch `sbx-update/v<version>`,
   bumps `.github/sbx-version`, opens the PR, assigns it to the repository owner and starts CI on it.
   Open PRs for older sbx versions are closed as superseded.

If nothing needs to change, the PR only bumps the version file and is titled
`chore: confirm compatibility with sbx <version>`. Otherwise Claude picks a Conventional Commits title such as
`fix(plugin): read the renamed workspace field`, which releases a patch version after merging.

The PR body contains Claude's summary, a checklist and the full `--help` diff. **Always test by hand with a real
sandbox before merging**: the agent cannot start sandboxes, so it only sees what the help text and the release notes
say.

## Setup

Two things only the repository owner can do in the GitHub settings:

1. **Secret** under *Settings → Secrets and variables → Actions → New repository secret*, one of:
   - `ANTHROPIC_API_KEY`: an API key from the [Claude Console](https://console.anthropic.com/). Best a key just
     for this workflow, with a spend limit.
   - `CLAUDE_CODE_OAUTH_TOKEN`: uses your Claude Pro/Max subscription instead. Create it locally with
     `claude setup-token`.
2. **Let Actions open PRs** under *Settings → Actions → General → Workflow permissions*: tick
   *Allow GitHub Actions to create and approve pull requests*. (The workflow never approves or merges anything.)

Until Docker publishes a version newer than the one in `.github/sbx-version`, a run only does the check and stops.

## Good to know

- **CI on these PRs:** pushes and PRs made with the workflow token do not trigger other workflows. That is why
  the workflow starts CI itself (`workflow_dispatch`); the required check "CI result" then shows up on the PR as
  usual. If you push to the branch yourself, CI runs normally.
- **Running again:** start the workflow with `force` (and the version). An open PR for that version is updated,
  otherwise a new one is opened.
- **Untrusted input:** the release notes and the help text come from Docker and are passed to Claude as data. Claude
  can only edit files and run the test script; the token in that job is read-only, and changes to `.github/` are
  dropped in the **pr** job, which runs no code from the agent. A human reviews every PR before it is merged.
- **Costs:** one run per sbx release, typically a few minutes of Claude time. Days without a new release cost nothing
  but a few seconds of Actions time.

## Security advisories (separate from compatibility)

The plugin and web UI compare the installed stable CLI version (and host platform)
with the reviewed data in `web-ui/src/backend/sbx-advisories.json`. Both ship the
same catalog; no live feed is fetched and no sandbox action is blocked. A missing,
unrecognized or prerelease version is not a clean result. A non-match only means
that none of the catalog entries matches, not that the host or sandbox is secure;
the UIs then show nothing.

When reviewing an sbx-watch PR, check [Docker security announcements](https://docs.docker.com/security/security-announcements/)
and update the catalog as needed. Docker publishes structured CNA records via the
[CVE List V5](https://github.com/CVEProject/cvelistV5) (for example
[CVE-2026-136998](https://www.cve.org/CVERecord?id=CVE-2026-136998),
[CVE-2026-77179](https://www.cve.org/CVERecord?id=CVE-2026-77179), and
[CVE-2026-79994](https://www.cve.org/CVERecord?id=CVE-2026-79994)).
Use the published `containers.cna.affected` ranges for Docker Sandboxes, not
Docker Desktop. The catalog currently supports stable, inclusive introduced and
exclusive fixed boundaries; an empty platforms list means no restriction is
specified. Check the original advisory for other applicability conditions; update
the reviewed date and add regression tests when changing the catalog. If a record
gives `lessThanOrEqual`, enter the next patch version as `fixed`.

The announcements page names only some of the published CVEs. Also search the CVE
List V5 for every record with the product `Docker Sandboxes`. Do this even when
there is no new release (the watch workflow otherwise skips it). Image and CA
updates are outside this version-only check.

The dashboard vendors these backend files; copy the catalog and evaluator there
when updating the advisory data.

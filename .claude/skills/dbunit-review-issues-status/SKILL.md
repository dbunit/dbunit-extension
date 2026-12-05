---
argument-hint: '[base release] [branch] [rows to apply]'
name: dbunit-review-issues-status
description: Reviews the commits that reference dbUnit GitHub issues and checks that each issue's GitHub state matches where its commits are. An issue whose fix is on main or in a release tag should be closed as completed in the right milestone, with an assignee, a type, labels that fit its commits, Status Done on the project board and a link to its merged pull request; an issue whose commits are only on an unmerged branch should still be open, In progress or In review, and linked to the branch or its pull request. It also flags milestones still open after their release, issues closed in a milestone without a commit, and changes.xml entries no commit backs. It writes an issue status review AsciiDoc, and applies the GitHub changes the maintainer approves. Use it whenever the user asks in the dbUnit repo to check, verify, reconcile or triage GitHub issue status, labels, project Status or Development links against commits, to apply or process rows of an issue status review, to close the issues of merged work, to check a milestone before or after a release, or whether the issues of a branch or release are closed. Use it too, without being asked, when a commit that references an issue lands on a working branch, to set that issue's milestone, Status and assignee. Do not use it to create issues (dbunit-issue-create), for GitHub PR review threads, or to edit changes.xml.
---

# Check dbUnit GitHub issue status against the commits

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-issues-status/` in the repository. The shell starts at the repository root. Run every Python script as `python -I -X utf8 <script>`.

The tracker is GitHub `dbunit/dbunit-extension`. Cite GitHub issue numbers, states and milestones only, never SourceForge ids or dates from the `sf-migration` header of a migrated issue body.

## The convention the review checks

The commits name their issues with `Refs: <n>` footer lines, and `src/changes/changes.xml` names them with `issue="<n>"`. Where an issue's commits are decides its expected state:

| Commits are | State | Milestone |
|---|---|---|
| in a release tag after the base (`dbunit-3.5.3`) | closed as completed | the earliest such release (`3.5.3`) |
| on `origin/main`, in no release tag | closed as completed | the next minor release (`3.6.0`) |
| on `releases/X.Y.x` after its last tag | closed as completed | the next patch release |
| only on the branch, not on `origin/main` | open | the release the branch ships in |

The release a branch ships in is the next patch of the release branch it was cut from (`3.5.4` for a branch from `releases/3.5.x`), and the next minor release for a branch from main. The work branch of a minor that starts at a patch tag ships in that minor, as its own `changes.xml` says. An issue whose commits ship in several releases has the milestone of the earliest: a fix on main that a branch carries to `3.5.4` belongs in `3.5.4`.

An issue is **delivered** when at least one commit that references it is in the first three rows: merged to `origin/main`, in a release tag, or on a release branch. Commits that are only on the branch being worked on do not deliver it, even when they are pushed and in an open pull request.

Every issue also has:
* **An assignee**: the GitHub logins that its `changes.xml` actions credit with `due-to`, which are the authors of the commits that own those actions; a commit an AI agent wrote counts as its committer's.
* **A type.** It follows the delivering commits: `fix` gives Bug, `feat` gives Feature, anything else gives Task. A type already set stays: a migrated issue's type tells its origin better than the commit prefix does.
* **Labels that fit its commits.**
  * Missing: the issue has none of the labels its commit scopes give (`dataset` gives `area: dataset`, `mariadb` gives `db: mysql`), or, when no scope gives one, no `area:`, `db:` or `format:` label at all. An issue whose commits are all `docs` needs only `documentation`, unless a scope gives an area: no area label fits a site page. A `format:` or `area: dataset/...` label counts for `area: dataset`. When all its commits have one type, the matching type label is needed too (`perf` gives `type: performance`), and a `!` commit needs `type: breaking-change`.
  * Unexpected: an `area:`, `db:`, `format:`, `type:` or `documentation` label that no commit scope or type, changed package or changed file name supports (`H2JsonDataType` supports `db: h2`, `format: json` and `area: dataset/datatype`), and `wontfix`, `invalid` or `duplicate` on delivered work. `area: ext`, `area: logging` and `type: regression` are never unexpected: the commits cannot show them.
* **A project item.** In project 5, "dbunit-extension Kanban", the Status is Done for a delivered issue, and In progress or In review for one only on the branch.
* **A Development link.** A delivered issue links the merged pull request that contains its commits; commits pushed straight to main have none, and need none. An issue only on the branch links the branch or its open pull request. A link made by hand counts, but GitHub allows only ten of them per pull request, so the fix uses a `Closes #<n>` line in the pull request's description instead.

On main, the milestone is the real next release, never the `changes.xml` SNAPSHOT version: the pom reads `3.5.1-SNAPSHOT` after `3.5.0` ships, but the next release is `3.6.0`. A backport has a new SHA on the release branch, so `git tag --contains` on a main commit does not find the patch release; the script matches the issue numbers instead.

## When a commit lands

CLAUDE.md wants an issue's milestone, project Status, and assignee set when a commit that references it lands on a working branch, not at the release. For that, run no full review:

1. `python -I -X utf8 scripts/issue_status.py . <work>/issue.json --branch <branch> --issue <n> [<n> ...]` prints each issue's differences and the commands that fix them.
2. Run the commands for the milestone and the Status without asking, and `gh issue edit <n> -R dbunit/dbunit-extension --add-assignee <login>` for the commit's author. Leave out of a printed command any other change, such as a label or the type, and ask about it. The missing Development link of a branch without a pull request needs nothing: GitHub can link an existing branch only on the issue page.
3. Run the script again: the three fields must report no problem.

## 1. Collect and compare

1. Run `git fetch --tags origin` so that the tags, `origin/main` and `origin/releases/*` are current.
2. Run `python -I -X utf8 scripts/issue_status.py . <work>/issue-status.json`. Options:
   * `--since <tag>` is the base release, by default the newest `dbunit-X.Y.0` tag on `origin/main`. Its own issues are out of scope; pass an older tag to include them.
   * `--branch <ref>` is the unmerged work, by default `HEAD`. When `HEAD` is on main, there is no branch range. Give a branch name: for a commit hash or a detached `HEAD`, the script prints a `NOTE` and checks neither the branch's pull request nor the Development links of its issues.
   * `--main <ref>` defaults to `origin/main`, `--project <n>` to 5, and `--offline` skips GitHub and only collects.
   * `--issue <n> [<n> ...]` checks only those issues, and prints the commands that fix each (see "When a commit lands").

   It needs the `read:project` scope of `gh`; without it GitHub refuses the project query with `INSUFFICIENT_SCOPES`. Ask the user to run `! gh auth refresh -h github.com -s read:project,project` (`project` is for applying Status changes).

   It is read-only. It reads every `Refs:` line of the raw commit bodies, because git's trailer parser drops a `Refs:` line that a blank line separates from the other trailers. It fetches the issues, and the merged pull requests of their commits, with batched GraphQL queries, and paginates every list call. For each fixable problem the JSON holds the command that fixes it, under `fixes`.
3. Read the printed summary. It prints a line only for an issue with a problem or a note, then a count of the issues that match; offline, it prints every collected issue. Each line gives the issue, where its commits are, `+branch` when the branch also references it, `cx` when a `changes.xml` release in scope lists it, its GitHub state and milestone, and its problems or notes. After the issues come the milestone checks:
   * a milestone still open after its release was tagged;
   * an issue closed as completed in a milestone in scope that no commit references;
   * an issue still open in a released milestone.

   Last come the `ALERT:` lines: a pull request that an issue must be linked to and that already has ten issues linked by hand, GitHub's limit. On an open pull request, `link_pr.py` still links with `Closes` lines. On a merged pull request a link made on the issue page fails, so the maintainer must unlink another issue first or leave the issue unlinked. Repeat every alert at the top of the report and in the review's Alerts section.
4. Run `python -I -X utf8 .claude/skills/dbunit-review-commits-accuracy/scripts/credit_check.py . <base> <branch>`, with the base of the branch's range. It prints an `ASSIGNEE` line, with the `gh issue edit` command that fixes it, for each issue not assigned to the logins its actions credit. Its `CREDIT` lines, a wrong `dev` or `due-to` in `changes.xml`, are for `dbunit-review-commits-accuracy`.

## 2. Judge each row

The script derives the expected state mechanically. Read the commits before you call a difference a mismatch (`git show <sha>`, `gh issue view <n> -R dbunit/dbunit-extension`):

* **Context references.** A commit can name an old issue for background. For example, a docs commit names issue 673 (milestone `v2.6.*`) to explain a behavior. The script marks an issue closed in an earlier release as a note. Leave its milestone alone; the maintainer kept issue 206 in its migrated milestone for this reason.
* **Follow-ups of released work.** A branch commit that corrects an issue released earlier (issue 752 of `3.5.0`) leaves that issue closed. If the commit changes released behavior, the repository's rule is a new issue. Recommend one; do not create it.
* **Features that span branches.** An issue on main with more commits on the branch (`+branch`) is closed when main has delivered it. The branch commits refine it in the same milestone.
* **Partial delivery.** If the issue text asks for more than the commits deliver, an open issue can be right. Say what is left.
* **No commit.** An issue closed in the milestone without a commit may be docs-only work, a duplicate, or one that was already fixed; check its comments and close reason before you recommend a change.
* **Pull requests.** A `Refs:` number that is a pull request, not an issue, is a wrong footer. Report it; never rewrite a commit on main.
* **Labels.** The label rule is a heuristic; read the issue before you recommend a change. A label for a format or a database that the bug affects can be right even when the fix touches only shared code: issue 1031 is a datatype bug that shows in the XLS, YAML and JSON formats. Recommend removing a label only when the issue text does not support it either.
* **Project Status.** "On hold/Waiting" on an issue only on the branch can be the maintainer's choice; ask before you change it.
* **Development.** A `Closes #<n>` line in the open pull request's description is the fix for an issue only on the branch; GitHub closes the issue when the pull request merges, which is the state the issue should then have. A pull request merged before the issue existed cannot have been linked at merge time; it can be linked on the issue page now. GitHub's documentation says nothing on whether a closing keyword added to an already merged pull request links the issue, so for a merged pull request recommend the link on the issue page.
* **Assignee.** The assignees are the logins `credit_check.py` expects: the authors of the commits that own the issue's actions. Someone else's later commit under the same issue adds no assignee. For an issue without an action, recommend the delivering commit's author when they have a GitHub account, and the maintainer otherwise.

## 3. Write the review

Write the doc from `references/review-template.adoc` into `DBUNIT_PLANS_DIR` (set in `.claude/settings.local.json` under `"env"`; ask if it is unset), as `issue-status-review-<yyyymmdd>.adoc`. Write it as you go, so that a lost session loses nothing.

* List every row with a problem or a note, and the milestone rows. Leave out the rows that match, but give their count.
* Columns end with Claude Recommendation (`Do` or `No action`), the GitHub change to make, and Status, with Status rightmost. Status is `TODO`, `Done (<date>)` or `No action`. "Skipped" is the maintainer's value; never set it yourself.
* Give the exact command for each Do row in the Change cell.
* Say what was not checked: the issue text, the fields of the project other than Status, and issues that no commit or `changes.xml` entry of the range names.

## 4. Report and wait

Report the alerts first, then the Do rows, the notes and the milestone rows, each with its evidence and your recommendation. Change nothing on GitHub until the maintainer says which rows to apply. Editing an issue notifies its subscribers and cannot be taken back silently.

End the report with how to go on. The maintainer chooses rows in any of these ways:
* "apply the issue status review" (or "process it"): apply every Do row whose Status is `TODO`. Before saying that, the maintainer can set Status `Skipped` in the doc on a row to leave out, or change a row's Claude Recommendation;
* "apply 950, 1058-1060 and milestone 3.5.3": apply those rows, by issue number or milestone title;
* "apply all but the labels", or "only the project Status": apply the Do rows of those kinds of change.

A row whose Claude Recommendation is `No action` is applied only when the maintainer names it and says what to change.

## 5. Apply, when told to

1. Check triage rights: `gh api repos/dbunit/dbunit-extension --jq .permissions`. Without `triage`, write the commands into the doc for the maintainer to run.
2. Read the review doc again, for the Status and recommendation cells the maintainer changed. Rerun the script and apply only rows whose GitHub state is still the one the doc recorded. Someone may have changed an issue in the meantime.
3. Apply the approved rows:
   * milestone, assignee and type, batched per value: `gh issue edit <n> <n> -R dbunit/dbunit-extension --milestone 3.6.0 --add-assignee <login> --type Bug`. GitHub can fail some issues of a large batch with "Something went wrong"; run those again one at a time;
   * close one at a time, since `gh issue close` takes one number: `gh issue close <n> -R dbunit/dbunit-extension --reason completed`;
   * labels: `gh issue edit <n> -R dbunit/dbunit-extension --add-label "area: database" --remove-label "db: oracle"`;
   * project Status: `gh project item-edit --id <item id> --project-id <project id> --field-id <Status field id> --single-select-option-id <option id>`, with the ids from the `fixes` and `context` of the JSON; an issue not in the project first needs `gh project item-add 5 --owner dbunit --url <issue url>`;
   * Development, for an issue only on the branch: `python -I -X utf8 scripts/link_pr.py <pull request> <n> <n> ...`. It prints the description it would write; rerun it with `--apply` to write it. It keeps the description, appends a `Closes #<n>` line for each issue no closing keyword names yet, and refuses a pull request that is not open or does not target the default branch, where GitHub ignores the keywords. Batch all the approved issues of one pull request in one call;
   * Development, for a delivered issue: the maintainer links the merged pull request on the issue page, under Development. Put the issue and pull request numbers in the report;
   * a close reason from `not planned` to `completed`: `gh api -X PATCH repos/dbunit/dbunit-extension/issues/<n> -f state=closed -f state_reason=completed`;
   * reopen an issue closed too early: `gh issue reopen <n> -R dbunit/dbunit-extension`;
   * close a released milestone: `gh api -X PATCH repos/dbunit/dbunit-extension/milestones/<number> -f state=closed`.
4. Rerun the script. The applied rows must now report no problem, except the Development rows of delivered issues that wait for a link made on the issue page.
5. Set each applied row's Status to `Done (<date>)` and report what changed.

After a change to `issue_status.py`, run `python -I -X utf8 .claude/skills/dbunit-review-issues-status/scripts/test_issue_status.py <empty work dir>`.

Never comment on an issue, create one, push, or edit a commit as part of this skill. The only pull request change is the `Closes #<n>` lines of `link_pr.py`.

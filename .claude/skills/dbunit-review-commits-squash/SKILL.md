---
argument-hint: '[base] [groups to apply]'
name: dbunit-review-commits-squash
description: Reviews a dbUnit branch for commits to squash into earlier commits of the same branch, and applies the groups the maintainer approves. It draws candidates from several signals (blame links, follow-up wording, issue halves, late docs and tests, code added then removed), keeps only churn on one topic, proves each group with a merge-tree replay and a compile of every changed commit, and writes a commit squash analysis AsciiDoc with Claude Recommendation, Skip Reason and Status columns. Use it whenever the user asks in the dbUnit repo to review, analyze or clean up a branch's commits for squashing, find squash candidates or churn, consolidate commits per feature or fix, apply squash groups, or re-run a squash review after a round. Do not use it to fold existing fixup! or amend! commits with an autosquash (the dbunit-review-code-fix skill and CLAUDE.md cover that), or to place a new fix while committing, or to check that messages and changes.xml are accurate (dbunit-review-commits-accuracy).
---

# Review a dbUnit branch for squashing

Paths such as `scripts/` are relative to this skill's folder, `.claude/skills/dbunit-review-commits-squash/` in the repository. The shell starts at the repository root. Run every Python script as `python -I -X utf8 <script>`: on Windows the console code page cannot print every character in commit messages.

## What the maintainer wants

The goal is a history of well organized, clear, focused, sequenced commits: for each new feature or fix, the final good commit, without the intermediate commits that redid it. Commit hashes changing does not matter. Churn and focus do.

The rules for history rewrites are in the "Commits" section of the repository `CLAUDE.md` ("History rewrites", the author rules and the message rules). Follow them; this skill adds the procedure. In short:
* Squash only churn on one topic. Churn is a later commit that redoes, corrects, completes or extends an earlier commit's change to the same component and behavior.
* Distinct fixes stay separate commits, even under one issue. An issue number is not a topic: one issue can be a whole feature with dozens of separate fixes. A group cut by issue number is a dumping ground, and the maintainer rejects those.
* "Fewer commits" is never a reason to squash.

## Settings

`DBUNIT_PLANS_DIR` (set in `.claude/settings.local.json` under `"env"`) is the folder for the analysis doc. If it is unset, ask where to write it. Name the doc `<branch>-commit-squash-analysis.adoc` and write it as you go, section by section, so that a lost session loses nothing.

## 1. Fix the range

* **Head.** Run `git log --oneline -1` before you start and again before you write hashes. The maintainer may rewrite the branch in the same checkout while you work.
* **Base.** Use `git merge-base <branch> origin/main` unless the user names another base. Never rewrite `main`, a release tag or a released commit, so a fold target must lie inside the range.
* **Facts.** Run `bash scripts/range_facts.sh . <base> <head>`. It stops on merge commits, a release tag inside the range, or a head already on main. It also lists:
  * the commits per author;
  * commits whose patch is already on a release branch, which stay as they are;
  * repeated subjects, whose commits you must address by SHA;
  * commits with an empty body, whose diff you must read to learn their topic.
* **Numbering.** Number the commits by position in `git log --reverse <base>..<head>`, with 1 the oldest. Every round renumbers, so say which history a number belongs to, and write an older round's numbers as `o<n>`.
* **Git.** `git merge-tree --merge-base` needs git 2.40 or later.

## 2. Draw candidates from several signals

No single signal is enough, and each one finds pairs the others miss. Gather candidates from all of them, then judge each candidate by topic in step 3.

1. **Blame links.** Run `python -I -X utf8 scripts/blame_deps.py . <base> <head> <work>/blame-deps.json` in the background (it takes minutes). Then print it with `scripts/deps_view.py <json> 2`. A line like `L rewrites T: n lines` means commit L changed lines that commit T wrote. Links of two lines or more are the main source. A one-line link is often only a neighbouring insertion, but it counts when both messages name the same behavior. Changelog links are listed apart, because each new action sits next to the previous one.
   Example: 190 rewrote 18 lines of 181, and both concern a collecting failure handler failing the test.
2. **Follow-up wording.** Read every message. Look for one commit that names another's work: "as X does", "the oldest-supported-versions job", "fixes what N left open", "without this, N is a regression", or a class or method that the earlier commit added.
   Example: "as the release sites already do" tied a third site of one bug to the first two.
3. **Halves of one issue.** Two commits with the same `Refs:` that fix one problem, such as the YAML half and the JSON half of one issue. A shared issue alone is not enough; most commits of a feature share its issue.
4. **Late docs, tests and changelog.** A commit that only documents, tests or records an earlier commit's change of the same range belongs with it.
   Example: two docs commits explained the behavior a transaction fix left.
5. **Regression fixes.** A later commit that makes an earlier commit of the range work, such as quoting the column names a new select introduced.
6. **Code added then removed.** Run `python -I -X utf8 scripts/added_removed.py . <base> <head>`. A method added by one commit and deleted by a later one is churn that blame can miss when the later commit deletes the whole block.
   Example: this found a rename commit whose helper the redesign of the same day deleted.
7. **Same file, same topic, no shared lines.** For each file, list the range's commits on it (`git log --oneline <base>..<head> -- <file>`) and read what each changed (`git show`). Blame only shows line overlap. A commit on the same topic can edit a neighbouring section, as two "Update CLAUDE.md" commits did.
8. **Helper leads.** Run `bash scripts/helper_inputs.sh . <base> <head> <work>/helpers`. Start the three read-only helper agents of `.claude/agents/` on it, unless the user says not to:
   * `search` maps commits to feature areas and lists the shared files per area;
   * `grep` finds file, issue and wording chains across the messages and name-status lists;
   * `docs` quotes the git or GitHub reference where a rule depends on it.

   Their output is leads only. Replay and judge every pair yourself, and drop their file-only pairs, which are the same class with a different problem.

## 3. Judge each candidate by topic

A group is **Do** only when it is churn on one topic: one component and one behavior, with the later members redoing, correcting, completing or extending the first. Otherwise it is **Skip**, with one of these reasons in the Skip Reason cell:
* "Two problems": for example, a double run and a lost registration.
* "Separate fixes, not churn."
* "Not focused: mixes topics": what a cluster by issue number produces.
* "A refactor and a behavior fix: two changes."
* "One issue per commit is preferred over fewer commits": the members carry separate issues and are not churn.
* "Rides along only to make it fit": a member that is in the group only because another member's blame needs it, which makes the commit unfocused.
* "Taken by another group": a commit can be in one group only.
* "Not feasible": blocked by blame or a conflict even in the best landing; say which.

A group whose members are the same change split over commits is Do, even when the members carry two issues. A pair the one-issue rule would split can still be Do under the topic rule: two commits about how the Spring listener is registered, where the second rewrote 36 lines of the first, became one commit.

## 4. Authors

* **Find the contributors.** List the authors with `range_facts.sh`. An author other than the maintainer and Claude is a contributor; a bot is a contributor too.
* **Default groups.** A group has one author. Claude's commits may fold into the maintainer's.
* **Contributor groups.** A group that would fold a contributor's commit into another author's goes in its own "cross-author" table, Skip until the maintainer approves that pair. When the maintainer approves it:
  * the author whose commit carries the substance stays the author, set with `@by=<n>` in the plan;
  * the other author gets a `Co-Authored-By` trailer ("+co" in the message bodies);
  * never mix substantial work of both authors into one commit.
* **Same-author groups.** A group of one contributor's own commits keeps that contributor as the author.
* **Dates.** A squashed commit keeps its oldest member's author date. Its committer date is the rewrite time, as in any rebase.

## 5. Prove each candidate

Work in a throwaway shared clone, never in the checkout: `bash scripts/make_clone.sh . <work>/clone <base> <head>`. The clone scripts read `base..tip` there, and nothing they do moves a ref of the working repository.

Write the candidates to a plan file, one group per line: `NAME: [late] n n n [@by=n]`. Then:

1. **Blame feasibility.** Run `python -I -X utf8 scripts/check_groups.py <json> <plan>`.
   * An early landing puts the group at its first member, so the later members move back. A late landing puts it at its last member, so the earlier members move forward.
   * The script reports each landing's blockers. It also flags commits of other authors inside the span, which the move replays on a new parent.
2. **Replay.** `python -I -X utf8 scripts/replay_group.py <clone> <plan>` replays each group alone with `git merge-tree`, and `scripts/replay_all.py <clone> <plan> <out>` replays them all together. A conflict in the changelog alone is not a blocker, because the build word-merges it.
3. **Unblocking.** If neither landing replays, try these in order:
   1. **The other landing.**
   2. **Move the blocker.** Find a commit inside the span whose code no later commit touches, and move it past the group. Edit `order.txt` by hand for this (see step 4). Example: "Remove ConnectionPreservingOperationListener" moved to just after the group that removed its last user.
   3. **Split by path** (`scripts/split_commit.py`). Do this only when it saves a commit; a split adds one. The first half gets the commit's times moved back by up to 15 minutes, still after its parent's; check both halves against the branch's time rules. To plan on the split history, point the clone's tip at it: `git -C <clone> update-ref refs/heads/tip refs/heads/<outref>`; its positions after the split move up by one.

   When a moved commit's changelog wording collides with a later rewrite of the same sentence, set that step's changelog with an override. In the `build_order.py` overrides file:
   * `orig <n>` uses commit n's changelog as it is;
   * `rev <n> <pairs.tsv>` uses it with the moved edits undone by `changelog_reverse.py`.
4. **Build and compile.** `scripts/mk_order.py <clone> <plan> order.txt` turns the plan into an explicit order, which you may edit. `scripts/build_order.py <clone> order.txt <msgdir> <ref>` builds it in the clone. It reuses the unchanged commits before the first group, so their SHAs stay. It writes `<ref>-changed.txt` in the current directory, every commit whose tree the branch never had: it compares with `orig`, the branch as `make_clone.sh` found it, so a split half's tree is new too, also in a commit before the first group.

   Compile every one of them with `bash scripts/compile_changed.sh <clone> <short worktree path> <ref>-changed.txt <result>`. This includes the commits between a group's members, whose trees never existed before. The script verifies each checkout and skips trees already built.

   A clean replay is not proof. In the first real use:
   * a group did not compile without a member that blame did not link;
   * a late landing broke the 13 commits between its members;
   * a moved test needed an import that an unmoved commit adds.

   Only the compile found these. This compile rule is for reorders and squashes. For a round of fixups, the dbunit-review-code-fix skill's lighter checks are enough.
5. **Pick one.** When two groups share a commit, `plan.py` refuses the plan. Choose one group, and mark the other "Taken by another group".

Run long jobs in the background and wait for the completion notice.

## 6. Write the analysis

Write the doc from `references/analysis-template.adoc`. Keep its sections and columns. The maintainer reads the tables to decide and edits the Status cells.
* Columns end with Claude Recommendation (`Do` or `Skip`), Skip Reason, and Status, in that order, with Status rightmost. A Do row has an empty Skip Reason.
* Status is `TODO`, `Done <sha>` or `No action`. "Skipped" is the maintainer's value: keep it where the maintainer set it, and never set it yourself.
* Evidence gives the blame links (`L rewrites T: n lines`), the landing, the replay result and the compile result.
* Keep the "Considered and left out" section. It lists same-topic pairs that cannot be squashed and pairs that would erase a contributor's credit, each with its reason.
* Say what was not checked.

## 7. Report and wait

Report the Do set, its commit count before and after, the cross-author rows that need approval, and the pick-one choices. Explain each decision with an example, its good and bad, and your pick. Apply nothing until the maintainer says which groups to apply.

## 8. Apply, when told to

1. Run `git log --oneline -1` and check that the head is still the one the analysis used. If it moved, rebuild on the new head first. A head that only gained commits needs only the new steps checked.
2. **Messages.** Write `<msgdir>/bodies.txt`: per group, `@@@ NAME n n n [+co]`, then a subject and body that describe the combined final state, as `CLAUDE.md` says. Never write the history of the members into it. Run `python -I -X utf8 scripts/assemble_msgs.py <clone> <msgdir>`. It adds the members' trailers, deduplicated, in one footer block in the `CLAUDE.md` order, and checks the format rules. Show the messages to the maintainer before moving the branch.
3. Build the final history with the message files, then compile every changed commit (step 5.4). Reuse the OK trees of earlier builds.
4. Make a backup branch: `git branch <prefix>backup/<branch>-<yyyymmdd>-pre<round> <head>`, with the person's branch prefix that CLAUDE.md describes.
5. Bring the commits over and check them:
   * `git fetch <clone> <ref>`;
   * `bash scripts/verify_rewrite.sh . <base> <head> FETCH_HEAD`.

   It must report an equal tree, the base and every release tag still ancestors, and the author counts you expect. It must also report no unchanged commit with a new author or date, and no leftover commit.
6. Move the branch with a compare-and-swap, so that a concurrent change by the maintainer is not overwritten: `git update-ref -m "squash <round>" refs/heads/<branch> <new> <head>`. The trees are equal, so the index and the working tree stay clean.
7. **Update the doc.** Mark the applied rows `Done <sha>` and record the backup and the new tip. Every rebuild gives the commits after the first group new SHAs, so refresh every Done SHA in the doc for the new history.
8. **Clean up.** Remove the clone's worktree and the clone. Keep the backup branches; the maintainer deletes them.
9. **Report.**
   * Report the new tip from a fresh `git log --oneline -1`.
   * Say that a push needs `--force-with-lease` and that you have not pushed. On an open pull request, a push marks the review threads outdated, reruns CI, and can make the review bots review the whole pull request again.
   * Offer a re-review of the new state. A round can make new groups feasible, for example a group whose blocker was folded.
   * Offer the database profiles, which the maintainer usually runs after a rewrite.

Never push, never open a pull request, and never rewrite `main`.

## Traps

* **CRLF line endings.** A file written by Python on Windows has CRLF line endings by default. A bash `while read` loop then passes `sha\r`, the checkout fails silently, and an "OK" builds the wrong tree. The scripts write LF; check any list you write yourself.
* **Inline Python.** A `python - <<'EOF'` heredoc in Git Bash can hang. Write the script to a file.
* **Long paths.** Put the compile worktree on a short path. On Windows, the scratchpad path plus the longest tracked path plus `target/` passes MAX_PATH.
* **rerere.** The clone has `rerere.enabled=false`. A recorded resolution from another reorder can apply silently in the wrong direction.
* **Interactive rebase.** `git rebase -i` is refused by the permission classifier, and the members are already in the history, so a `fixup!` cherry-picked onto the tip would be empty. Build the history with the scripts instead.
* **Hashes.** A hash in an earlier round's text is stale after a rebuild. Quote hashes only from the history you name.

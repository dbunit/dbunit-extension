#!/bin/bash
# Checks a rebuilt history against the old one before the branch moves, and again after:
# the tree is equal, the base and every release tag are still ancestors, the commit count, the
# commits per author, and which subjects are new or gone. It also lists commits whose author or
# author date differ from the original commit with the same message.
# usage: verify_rewrite.sh <repo> <base> <old tip> <new tip>
repo="$1"; base="$2"; old="$3"; new="$4"
if [ -z "$new" ]; then
  echo "usage: verify_rewrite.sh <repo> <base> <old tip> <new tip>" >&2
  exit 2
fi
fail=0
if [ "$(git -C "$repo" rev-parse "$old^{tree}")" = "$(git -C "$repo" rev-parse "$new^{tree}")" ]; then
  echo "tree equal: yes"
else
  echo "tree equal: NO"; git -C "$repo" diff --stat "$old" "$new"; fail=1
fi
git -C "$repo" merge-base --is-ancestor "$base" "$new" && echo "base is an ancestor: yes" || { echo "base is an ancestor: NO"; fail=1; }
for t in $(git -C "$repo" tag --list 'dbunit-*'); do
  if git -C "$repo" merge-base --is-ancestor "$t" "$old" && ! git -C "$repo" merge-base --is-ancestor "$t" "$new"; then
    echo "release tag $t is no longer an ancestor"; fail=1
  fi
done
echo "commits: $(git -C "$repo" rev-list --count "$base..$old") -> $(git -C "$repo" rev-list --count "$base..$new")"
echo "commits per author, old:"; git -C "$repo" shortlog -sn "$base..$old" | sed 's/^/  /'
echo "commits per author, new:"; git -C "$repo" shortlog -sn "$base..$new" | sed 's/^/  /'
tmp=$(mktemp -d)
git -C "$repo" log --format='%s' "$base..$old" | sort > "$tmp/old-subjects"
git -C "$repo" log --format='%s' "$base..$new" | sort > "$tmp/new-subjects"
echo "subjects only in the new history (the squashed commits):"
comm -13 "$tmp/old-subjects" "$tmp/new-subjects" | sed 's/^/  /'
echo "subjects gone from the new history (folded members):"
comm -23 "$tmp/old-subjects" "$tmp/new-subjects" | sed 's/^/  /'
git -C "$repo" log --format='%B%x00%an <%ae> %ad%x01' --date=raw "$base..$old" > "$tmp/old-meta"
git -C "$repo" log --format='%B%x00%an <%ae> %ad%x01' --date=raw "$base..$new" > "$tmp/new-meta"
python -I -X utf8 "$(dirname "$0")/compare_meta.py" "$tmp/old-meta" "$tmp/new-meta" || fail=1
rm -rf "$tmp"
exit $fail

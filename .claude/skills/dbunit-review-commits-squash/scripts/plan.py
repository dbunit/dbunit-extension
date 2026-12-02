"""Reads a group plan, shared by replay_group.py, replay_all.py and mk_order.py.

One group per line: "NAME: [late] n n n [@by=n]"
  n        1-based positions in base..tip of the clone (1 = oldest commit);
  late     the group lands at its last member (earlier members move forward); default early,
           landing at the first member (later members move back);
  @by=n    the member whose author the squashed commit keeps; default the landing member.
Lines starting with "#" are comments.
"""


def read_plan(path):
    groups = []
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        name, rest = line.split(":", 1)
        toks = rest.split()
        late = "late" in toks
        by = next((int(t[4:]) for t in toks if t.startswith("@by=")), None)
        members = sorted(int(t) for t in toks if t.isdigit())
        if len(members) < 2:
            raise SystemExit(f"group {name} needs two members or more")
        if by is not None and by not in members:
            raise SystemExit(f"group {name}: @by={by} is not a member")
        groups.append({"name": name.strip(), "late": late, "by": by, "members": members})
    seen = {}
    for g in groups:
        for n in g["members"]:
            if n in seen:
                raise SystemExit(f"commit {n} is in {seen[n]} and {g['name']}: pick one")
            seen[n] = g["name"]
    return groups

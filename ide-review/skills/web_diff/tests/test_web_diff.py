"""What the page is given: git's own answer for each kind of change, and rows that show every line once."""
from __future__ import annotations

import json
import shutil
import subprocess
from pathlib import Path

import pytest

from skills.web_diff import push

HERE = Path(__file__).resolve().parents[1]


def run(repo, *args):
    subprocess.run(["git", "-C", str(repo), "-c", "user.name=t", "-c", "user.email=t@example.com", *args], check=True,
                   capture_output=True)


@pytest.fixture
def repo(tmp_path):
    run(tmp_path, "init", "-q")
    (tmp_path / "src").mkdir()
    (tmp_path / "src/Shop.java").write_text("".join("line %d\n" % i for i in range(1, 31)))
    (tmp_path / "src/Old.java").write_text("".join("same %d\n" % i for i in range(20)))
    (tmp_path / "gone.txt").write_text("bye\n")
    (tmp_path / "pic.bin").write_bytes(b"\0\1")
    run(tmp_path, "add", "-A")
    run(tmp_path, "commit", "-qm", "one")
    return tmp_path


def change(repo):
    lines = (repo / "src/Shop.java").read_text().splitlines()
    lines[4] = "changed"
    lines.insert(10, "added")
    del lines[20]
    (repo / "src/Shop.java").write_text("\n".join(lines) + "\n")
    (repo / "src/Old.java").rename(repo / "src/Näme with space.java")
    (repo / "gone.txt").unlink()
    (repo / "pic.bin").write_bytes(b"\0\2")
    (repo / "ShopTest.java").write_text("a\nb\n")


def test_every_kind_of_change_on_disk_and_between_commits(repo):
    change(repo)
    index = (repo / ".git/index").read_bytes()
    disk = {f["path"]: f for f in push.collect(str(repo), "HEAD", push.WORKTREE)}
    assert (repo / ".git/index").read_bytes() == index, "reading a diff must not write the index"
    assert disk["src/Shop.java"]["hunks"] == [[5, 1, 5, 1], [11, 0, 11, 1], [20, 1, 21, 0]]
    assert disk["gone.txt"]["status"] == "D" and disk["gone.txt"]["gone"] == 1
    assert disk["pic.bin"]["binary"] and disk["pic.bin"]["hunks"] == []
    assert disk["ShopTest.java"]["status"] == "A" and disk["ShopTest.java"]["add"] == 2
    run(repo, "add", "-A")
    run(repo, "commit", "-qm", "two")
    both = {f["path"]: f for f in push.collect(str(repo), "HEAD~1", "HEAD")}
    moved = both["src/Näme with space.java"]
    assert (moved["status"], moved["old"], moved["hunks"]) == ("R", "src/Old.java", [])
    assert both["src/Shop.java"]["hunks"] == disk["src/Shop.java"]["hunks"]


def node(script):
    if not shutil.which("node"):
        pytest.skip("node is not installed")
    r = subprocess.run(["node", "--input-type=module", "-e", script], capture_output=True, text=True)
    assert r.returncode == 0, r.stderr
    return json.loads(r.stdout)


def test_rows_show_every_line_once_and_pair_equal_lines(repo):
    change(repo)
    f = next(f for f in push.collect(str(repo), "HEAD", push.WORKTREE) if f["path"] == "src/Shop.java")
    rows = node("""
      import { align, splitLines } from %s;
      const f = %s;
      process.stdout.write(JSON.stringify(align(splitLines(f.left).length, splitLines(f.right).length, f.hunks)));
    """ % (json.dumps((HERE / "static/rows.js").as_uri()), json.dumps({k: f[k] for k in ("left", "right", "hunks")})))
    left, right = f["left"].splitlines(), f["right"].splitlines()
    assert [r["l"] for r in rows if r["l"]] == list(range(1, len(left) + 1))
    assert [r["r"] for r in rows if r["r"]] == list(range(1, len(right) + 1))
    assert all(left[r["l"] - 1] == right[r["r"] - 1] for r in rows if r["t"] == "same")


def test_marks_and_moved_comments():
    got = node("""
      import { moved, pieces, wordDiff } from %s;
      const w = wordDiff("save(order);", "save(cart);");
      process.stdout.write(JSON.stringify({ w, far: wordDiff("abc def", "xyz + 1"),
        p: pieces([{ content: "save(" }, { content: "cart);" }], w.r).map((p) => [p.text, p.mark]),
        moved: [moved(["a", "b", "x"], 1, "x"), moved(["a"], 1, "gone")] }));
    """ % json.dumps((HERE / "static/rows.js").as_uri()))
    assert got["w"] == {"l": [[5, 10]], "r": [[5, 9]]} and got["far"] is None
    assert got["p"] == [["save(", False], ["cart", True], [");", False]]
    assert got["moved"] == [3, 0]


def test_every_theme_keeps_its_promised_contrast_on_every_line():
    low = node("""
      import { THEMES, contrast, readable } from %s;
      const low = [];
      for (const [id, t] of Object.entries(THEMES))
        for (const bg of ["bg", "add", "del", "addWord", "delWord"])
          for (const c of [t.ink, "#6a9955", "#808080", "#0000ff", "#fff"])
            if (contrast(readable(c, t, bg.endsWith("Word")), t[bg]) < t.least) low.push([id, bg, c]);
      for (const [id, t] of Object.entries(THEMES))
        for (const bg of ["bg", "lift"]) if (contrast(t.dim, t[bg]) < 4.5) low.push([id, "dim", bg]);
      process.stdout.write(JSON.stringify(low));
    """ % json.dumps((HERE / "static/themes.js").as_uri()))
    assert low == []


def test_files_are_a_tree_of_modules_and_folders_in_the_order_it_shows():
    paths = ["shop/src/main/java/com/acme/web/B.java", "shop/src/main/java/com/acme/web/deep/er/C.java", "shop/src/main/java/com/acme/a.java",
             "shop/src/test/java/com/acme/T.java", "README.md", ".github/OWNERS", "ui/src/components/x.ts"]
    got = node("""
      import { inOrder, tree } from %s;
      const t = tree(%s.map((path) => ({ path })), "acme");
      const show = (n) => [n.name, n.count, n.dirs.map(show), n.files.map((f) => f.name)];
      process.stdout.write(JSON.stringify([t.map(show), inOrder(t).map((f) => f.path)]));
    """ % (json.dumps((HERE / "static/tree.js").as_uri()), json.dumps(paths)))
    assert got[0] == [
        ["acme", 3, [[".github", 1, [], ["OWNERS"]], ["ui/src/components", 1, [], ["x.ts"]]], ["README.md"]],
        ["shop.main", 3, [["java/com/acme", 3, [["web", 2, [["deep/er", 1, [], ["C.java"]]], ["B.java"]]], ["a.java"]]], []],
        ["shop.test", 1, [["java/com/acme", 1, [], ["T.java"]]], []]]
    assert sorted(got[1]) == sorted(paths) and got[1][:3] == [".github/OWNERS", "ui/src/components/x.ts", "README.md"]


def test_the_icon_of_a_java_file_is_the_kind_of_its_type():
    kinds = {"@Data\npublic final class A {": "class", "// a class\npublic record A(": "record", "interface A {": "interface",
             "public @interface A {": "annotation", "public enum A {": "enum", "package x;": "class"}
    assert {t: push.kind("A.java", t) for t in kinds} == kinds
    assert push.kind("a.json", "") == "json"

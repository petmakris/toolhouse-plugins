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


def test_the_cursor_moves_selects_and_copies_as_in_an_editor():
    got = node("""
      import { move, copied } from %s;
      const lines = ["  int a = 1;", "", "return total;"];
      const at = (line, col, from = null) => ({ side: "r", line, col, want: null, from });
      const short = (s) => [s.line, s.col, s.from && [s.from.line, s.from.col]];
      const go = (s, ...keys) => short(keys.reduce((x, [k, o]) => move(lines, x, k, o), s));
      const S = { shift: true };
      process.stdout.write(JSON.stringify({
        keeps: go(at(1, 8), ["ArrowDown"], ["ArrowDown"]), wraps: go(at(1, 12), ["ArrowRight"]), back: go(at(2, 0), ["ArrowLeft"]),
        word: go(at(1, 0), ["ArrowRight", { word: true }]), indent: go(at(1, 5), ["ArrowLeft", { edge: true }]),
        select: go(at(1, 6), ["ArrowDown", S], ["ArrowDown", S]), undone: go(at(1, 6), ["ArrowRight", S], ["ArrowLeft", S]),
        shut: go(at(3, 6, { line: 1, col: 2 }), ["ArrowLeft"]), end: go(at(1, 0), ["ArrowDown", { edge: true }]),
        two: copied(lines, at(3, 6, { line: 1, col: 2 })), up: copied(lines, at(1, 2, { line: 3, col: 6 })), line: copied(lines, at(3, 1)),
      }));
    """ % json.dumps((HERE / "static/caret.js").as_uri()))
    assert got == {
        "keeps": [3, 8, None], "wraps": [2, 0, None], "back": [1, 12, None], "word": [1, 5, None], "indent": [1, 2, None],
        "select": [3, 6, [1, 6]], "undone": [1, 6, None], "shut": [1, 2, None], "end": [3, 13, None],
        "two": "int a = 1;\n\nreturn", "up": "int a = 1;\n\nreturn", "line": "return total;\n"}


def test_every_theme_keeps_its_promised_contrast_on_every_line():
    low = node("""
      import { THEMES, contrast, readable } from %s;
      const low = [];
      for (const [id, t] of Object.entries(THEMES))
        for (const bg of ["bg", "add", "del", "addWord", "delWord"])
          for (const c of [t.ink, "#6a9955", "#808080", "#0000ff", "#fff"])
            if (contrast(readable(c, t, bg), t[bg]) < t.least) low.push([id, bg, c]);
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


def test_a_saved_file_sends_only_itself_and_keeps_its_item(repo, monkeypatch):
    calls, store = [], {}
    monkeypatch.setattr(push.wc, "get_item", lambda sid, anchor, **_: {"body": store[anchor]} if anchor in store else None)
    monkeypatch.setattr(push.wc, "put_items", lambda sid, items, **kw: (calls.append((sorted(items), kw.get("keep"))), store.update(items)))
    change(repo)
    page = push.Page("s")
    page.show(push.collect(str(repo), "HEAD", push.WORKTREE, page.known), {"head": push.WORKTREE})
    ids = {f["path"]: f["id"] for f in store["__files__"]["files"]}
    calls.clear()
    page.show(push.collect(str(repo), "HEAD", push.WORKTREE, page.known))
    assert calls == [], "nothing changed, so nothing is sent"
    (repo / "A first.txt").write_text("new\n")
    (repo / "ShopTest.java").unlink()
    text = (repo / "src/Shop.java").read_text()
    (repo / "src/Shop.java").write_text("top\n" + text)
    again = push.collect(str(repo), "HEAD", push.WORKTREE, page.known)
    assert again == push.collect(str(repo), "HEAD", push.WORKTREE), "what is remembered must not change the answer"
    page.show(again)
    now = {f["path"]: f["id"] for f in store["__files__"]["files"]}
    assert now["src/Shop.java"] == ids["src/Shop.java"] and now["A first.txt"] not in ids.values()
    assert sorted(calls[0][0]) == sorted([now["src/Shop.java"], now["A first.txt"]])
    assert calls[-1][0] == ["__files__"] and ids["ShopTest.java"] not in calls[-1][1] and "__live__" in calls[-1][1]


def test_a_build_does_not_wake_the_page(repo):
    from skills.web_diff import live
    (repo / ".gitignore").write_text("build/\n")
    (repo / "build").mkdir()
    built = str(repo / "build/x.class")
    assert not live.of_interest(str(repo), {built})
    assert live.of_interest(str(repo), {built, str(repo / "src/Shop.java")})


def test_a_line_is_followed_when_lines_come_and_go_above_it():
    got = node("""
      import { follows } from %s;
      const was = ["a", "b", "c", "d", "e"];
      process.stdout.write(JSON.stringify([[1, ["a", "X", "b", "c", "d", "e"]], [4, ["a", "X", "b", "c", "d", "e"]], [4, ["c", "d", "e"]],
        [3, ["a", "b", "C", "d", "e"]], [3, ["a", "b", "d", "e"]], [5, []]].map(([n, now]) => follows(was, now, n))));
    """ % json.dumps((HERE / "static/rows.js").as_uri()))
    assert got == [1, 5, 2, 3, 2, 1]

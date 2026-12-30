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
          for (const c of [t.ink, "#6a9955", "#808080", "#0000ff", "#fff", undefined])
            if (contrast(readable(c, t, bg), t[bg]) < 7) low.push([id, bg, c]);
      for (const [id, t] of Object.entries(THEMES))
        for (const bg of ["bg", "lift"]) if (contrast(t.dim, t[bg]) < 4.5) low.push([id, "dim", bg]);
      process.stdout.write(JSON.stringify(low));
    """ % json.dumps((HERE / "static/themes.js").as_uri()))
    assert low == []


def test_the_black_code_theme_is_code_themes():
    got = node("""
      import { THEMES } from %s;
      import { CODE_THEME, CODE_GROUND } from %s;
      const t = THEMES.black;
      process.stdout.write(JSON.stringify([t.shiki === CODE_THEME, t.code, t.bg === CODE_GROUND, CODE_THEME.bg]));
    """ % (json.dumps((HERE / "static/themes.js").as_uri()), json.dumps((HERE / "static/code-theme.js").as_uri())))
    assert got == [True, "code-theme-dark", True, "#000000"]
    assert "@petmakris/code-theme" in (HERE / "static/code-theme.js").read_text().splitlines()[0]


def test_a_word_is_a_class_or_a_constant_by_its_case():
    got = node("""
      import { named } from %s;
      const t = { ink: "#FFF", words: { variable: "#aaa", method: "#bbb", type: "#ccc", constant: "#ddd" } };
      const run = (content, color, lang = "java") => named([[{ content, color }]], t, lang)[0].map((x) => x.content + x.color).join("|");
      process.stdout.write(JSON.stringify([run("Config", "#AAA"), run("({ROLE_A, ROLE_B})", "#fff"), run("goals", "#aaa"), run("Error", "#bbb"),
        run("\\"Config\\"", "#eee"), run("Config", "#aaa", "yaml"), run("T", "#fff")]));
    """ % json.dumps((HERE / "static/words.js").as_uri()))
    assert got == ["Config#ccc", "({#fff|ROLE_A#ddd|, #fff|ROLE_B#ddd|})#fff", "goals#aaa", "Error#ccc", '"Config"#eee', "Config#aaa", "T#fff"]


def test_files_are_a_tree_of_modules_and_folders_in_the_order_it_shows():
    # The IntelliJ viewer's FileGroups runs the same cases (FileGroupsTest).
    cases = json.loads((HERE / "tests/tree_cases.json").read_text())["cases"]
    got = node("""
      import { inOrder, tree } from %s;
      const show = (n) => [n.name, n.count, n.dirs.map(show), n.files.map((f) => f.name)];
      process.stdout.write(JSON.stringify(%s.map((c) => { const t = tree(c.paths.map((path) => ({ path })), c.root);
        return { tree: t.map(show), keys: t.map((n) => n.key), order: inOrder(t).map((f) => f.path) }; })));
    """ % (json.dumps((HERE / "static/tree.js").as_uri()), json.dumps(cases)))
    for case, mine in zip(cases, got):
        assert mine == {"tree": case["tree"], "keys": case["keys"], "order": case["order"]}, case["name"]
    assert len(got) == len(cases) >= 8


def test_test_code_is_told_from_production_code():
    # The IntelliJ viewer's TestPaths runs the same cases (TestPathsTest).
    cases = json.loads((HERE / "tests/test_paths_cases.json").read_text())
    got = node("import { isTest } from %s; process.stdout.write(JSON.stringify(%s.map(isTest)));" % (json.dumps((HERE / "static/tree.js").as_uri()), json.dumps(cases["tests"] + cases["code"])))
    assert got == [True] * len(cases["tests"]) + [False] * len(cases["code"])


def test_an_answer_names_files_of_the_diff_and_marks_diff_fences_as_the_cases_say():
    # The IntelliJ viewer's MessageParts runs the same cases (MessagePartsTest).
    cases = json.loads((HERE / "tests/prose_cases.json").read_text())
    got = node("""
      import { fileOf, fence } from %s;
      const c = %s;
      process.stdout.write(JSON.stringify([c.files.map((f) => fileOf(f.text, c.paths)), c.fences.map((f) => fence(f.info, f.text))]));
    """ % (json.dumps((HERE / "static/prose.js").as_uri()), json.dumps(cases)))
    assert got[0] == [f["to"] for f in cases["files"]]
    assert got[1] == [f["out"] for f in cases["fences"]]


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


def test_what_is_not_staged_is_a_list_of_its_own_against_what_is(repo, monkeypatch):
    change(repo)
    run(repo, "add", "-A")
    known = {}
    assert push.collect(str(repo), push.INDEX, push.WORKTREE, known) == []
    text = (repo / "src/Shop.java").read_text()
    (repo / "src/Shop.java").write_text("top\n" + text)
    (repo / "later.txt").write_text("new\n")
    index = (repo / ".git/index").read_bytes()
    new = {f["path"]: f for f in push.collect(str(repo), push.INDEX, push.WORKTREE, known)}
    assert (repo / ".git/index").read_bytes() == index
    assert sorted(new) == ["later.txt", "src/Shop.java"] and new["later.txt"]["status"] == "A"
    assert new["src/Shop.java"]["left"] == text and new["src/Shop.java"]["hunks"] == [[1, 0, 1, 1]]

    store = {}
    monkeypatch.setattr(push.wc, "get_item", lambda sid, anchor, **_: {"body": store[anchor]} if anchor in store else None)
    monkeypatch.setattr(push.wc, "put_items", lambda sid, items, **kw: store.update(items))
    page = push.Page("s")
    page.show(push.collect(str(repo), "HEAD", push.WORKTREE), None, list(new.values()))
    both = store["__files__"]
    ids = [{f["path"]: f["id"] for f in both[k]}["src/Shop.java"] for k in ("files", "unstaged")]
    assert ids[0] != ids[1] and store[ids[0]]["left"] != text and store[ids[1]]["left"] == text
    assert push.Page("s").ids == page.ids, "a new follower keeps the items"

    run(repo, "add", "src/Shop.java")
    (repo / "src/Shop.java").write_text("top 2\n" + text)
    again = {f["path"]: f for f in push.collect(str(repo), push.INDEX, push.WORKTREE, known)}
    assert again["src/Shop.java"]["left"] == "top\n" + text, "what was staged since is the left side"


def test_a_file_in_the_middle_of_a_merge_does_not_break_the_page(repo):
    run(repo, "checkout", "-qb", "other")
    (repo / "gone.txt").write_text("theirs\n")
    run(repo, "commit", "-qam", "theirs")
    run(repo, "checkout", "-q", "-")
    (repo / "gone.txt").write_text("ours\n")
    run(repo, "commit", "-qam", "ours")
    subprocess.run(["git", "-C", str(repo), "-c", "user.name=t", "-c", "user.email=t@example.com", "merge", "other"], capture_output=True)
    assert push.collect(str(repo), push.INDEX, push.WORKTREE) == []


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


def test_typing_keeps_every_line_paired_as_git_would():
    got = node("""
      import { align } from %s;
      import { carry, comment, editHunks, indentOf, lineDiff, merge } from %s;
      let seed = 7;
      const rnd = (n) => (seed = (seed * 1103515245 + 12345) %% 2147483648) %% n;
      const bad = [];
      for (let round = 0; round < 400; round++) {
        const left = Array.from({ length: rnd(12) }, () => "abcde"[rnd(5)]);
        const right = [...left];
        let hunks = [];
        for (let k = 0; k < 6; k++) {
          const at = 1 + rnd(right.length + 1), removed = rnd(Math.min(3, right.length - at + 1) + 1), now = Array.from({ length: rnd(3) }, () => "abcdeXY"[rnd(7)]);
          right.splice(at - 1, removed, ...now);
          hunks = editHunks(hunks, left, right, at, removed, now.length);
          for (const h of [hunks, lineDiff(left, right)]) {
            const rows = align(left.length, right.length, h);
            const l = rows.filter((r) => r.l).map((r) => r.l), r = rows.filter((x) => x.r).map((x) => x.r);
            if (l.some((n, i) => n !== i + 1) || l.length !== left.length || r.some((n, i) => n !== i + 1) || r.length !== right.length
                || rows.some((x) => x.t === "same" && left[x.l - 1] !== right[x.r - 1])) bad.push([left.join(""), right.join(""), h]);
          }
        }
      }
      const back = ["a", "b"];
      process.stdout.write(JSON.stringify({ bad: bad.slice(0, 3), none: editHunks([[2, 1, 2, 1]], back, back, 2, 1, 1),
        both: merge("a\\nb\\nc\\nd\\n", "A\\nb\\nc\\nd\\n", "a\\nb\\nc\\nD\\ne\\n"), clash: merge("a\\nb\\n", "x\\nb\\n", "y\\nb\\n"), beside: merge("a\\nb\\nc\\n", "x\\nb\\nc\\n", "a\\ny\\nc\\n"),
        carry: carry([{ content: "int ", color: "k" }, { content: "a;", color: "v" }], "int a;", "int abc;").map((t) => t.content + t.color),
        on: comment(["  a", "", "    b"], "java"), off: comment(["  // a", "", "  //   b"], "java"), no: comment(["a"], "json"),
        unit: [indentOf(["a", "  b", "    c"]), indentOf(["a", "    b", " * c"]), indentOf(["\\tb"])] }));
    """ % (json.dumps((HERE / "static/rows.js").as_uri()), json.dumps((HERE / "static/edit.js").as_uri())))
    assert got["bad"] == [] and got["none"] == []
    assert got["both"] == "A\nb\nc\nD\ne\n" and got["clash"] is None and got["beside"] is None
    assert got["carry"] == ["int k", "av", "bcv", ";v"]
    assert got["on"] == ["  // a", "", "  //   b"] and got["off"] == ["  a", "", "    b"] and got["no"] is None
    assert got["unit"] == ["  ", "    ", "\t"]


def test_an_edit_reaches_the_disk_only_over_what_the_page_showed(repo, tmp_path_factory):
    from skills.web_diff import live
    change(repo)
    f = next(f for f in push.collect(str(repo), "HEAD", push.WORKTREE) if f["path"] == "src/Shop.java")
    disk = repo / "src/Shop.java"
    disk.chmod(0o755)
    edit = {"path": "src/Shop.java", "mark": f["mark"], "text": f["right"] + "ünd\n"}
    done = live.write(str(repo), {"src/Shop.java"}, edit)
    assert done["ok"] and disk.read_text() == edit["text"] and disk.stat().st_mode & 0o777 == 0o755
    late = live.write(str(repo), {"src/Shop.java"}, dict(edit, text="lost"))
    assert late == {"ok": False, "why": "changed", "mark": done["mark"]} and disk.read_text() == edit["text"]
    outside = tmp_path_factory.mktemp("other") / "x"
    outside.write_text("safe\n")
    (repo / "link").symlink_to(outside)
    for path in ("link", "../" + outside.name, str(outside), ".git/config", None):
        assert not live.write(str(repo), {"link", str(outside)}, {"path": path, "mark": "", "text": "x"})["ok"]
    assert outside.read_text() == "safe\n"


def test_only_text_a_browser_writes_back_unchanged_can_be_edited(repo):
    (repo / "crlf.txt").write_bytes(b"a\r\nb\r\n")
    (repo / "latin.txt").write_bytes(b"caf\xe9\n")
    (repo / "good.txt").write_text("a\n")
    (repo / "gone.txt").unlink()
    marks = {f["path"]: f.get("mark") for f in push.collect(str(repo), "HEAD", push.WORKTREE)}
    assert marks["good.txt"] and not marks["crlf.txt"] and not marks["latin.txt"] and not marks["gone.txt"]
    run(repo, "add", "-A")
    run(repo, "commit", "-qm", "two")
    assert not any(f["mark"] for f in push.collect(str(repo), "HEAD~1", "HEAD"))


def test_a_message_names_files_and_shows_changes():
    got = node("""
      const { fileOf, fence, prose } = await import(%s);
      const paths = ["a/src/Order.java", "a/test/OrderTest.java", "b/one/Same.java", "b/two/Same.java"];
      const el = (tag, props = {}, ...kids) => ({ tag, ...props, style: {}, kids });
      const flat = (n) => typeof n === "string" ? n : n.textContent ?? n.kids.map(flat).join("");
      const page = { el, paths, open() {}, code: (text, lang, marks) => el("pre", { textContent: lang + ":" + marks.join() }), choose: null };
      const draw = (t, more = {}) => prose(t, { ...page, ...more }).map((n) => [n.tag, flat(n)]);
      console.log(JSON.stringify({
        files: ["Order", "Order.java:45", "test/OrderTest.java:3-9", "Same", "order", "save()"].map((t) => fileOf(t, paths)),
        fence: fence("diff java", "@@ -1 +1 @@\\n-int a;\\n+int b;\\n int c;"),
        blocks: draw("# Hi\\n\\n| a | b |\\n|---|---|\\n| `x` | y |\\n\\n- one\\n\\n```java\\nint a;\\n```"),
        html: draw("<script>alert(1)</script>\\n\\n[x](javascript:alert(1))"),
        choices: [draw("```choices\\nYes\\nNo\\n```"), draw("```choices\\nYes\\nNo\\n```", { choose() {} })],
      }));
    """ % json.dumps((HERE / "static/prose.js").as_uri()))
    assert got["files"] == [{"file": 0, "line": 0}, {"file": 0, "line": 45}, {"file": 1, "line": 3}, None, None, None]
    assert got["fence"] == {"lang": "java", "text": "int a;\nint b;\nint c;", "marks": ["del", "add", ""]}
    assert [b[0] for b in got["blocks"]] == ["h3", "div", "ul", "pre"]
    assert got["html"][0][1].startswith("<script>")
    assert got["html"][1] == ["p", "x"]
    assert got["choices"] == [[], [["div", "YesNo"]]]


IMPORTING = {
    "java": ("package a;\n\nimport a.B;\n\nimport static a.C.d;\n\nclass X {\n  int important;\n}", {3, 5}),
    "typescript": ("import {\n  a,\n} from 'x';\nimport 'y';\nconst z = import('q');\nimport.meta.url;", {1, 2, 3, 4}),
    "python": ("import os\nfrom a import (\n    b,\n)\nfrom_here = 1", {1, 2, 3, 4}),
    "go": ("import (\n  \"fmt\"\n)\nfunc x() {}", {1, 2, 3}),
    "yaml": ("import: x", set()),
}


def test_imports_are_found_alike_on_both_ends():
    got = node("""
      const { importLines } = await import(%s);
      const all = %s;
      console.log(JSON.stringify(Object.fromEntries(Object.entries(all).map(([k, t]) => [k, [...importLines(t.split("\\n"), k)]]))));
    """ % (json.dumps((HERE / "static/rows.js").as_uri()), json.dumps({k: v[0] for k, v in IMPORTING.items()})))
    for lang, (text, lines) in IMPORTING.items():
        assert push.import_lines(text.split("\n"), lang) == lines, lang
        assert set(got[lang]) == lines, lang


def test_a_change_of_imports_is_no_change():
    left, right = "package a;\n\nimport a.B;\n\nclass X {\n  int a;\n}\n", "package a;\n\nimport a.B;\n\nimport a.C;\n\nclass X {\n  int b;\n}\n"
    hunks = [[5, 0, 5, 2], [6, 1, 8, 1]]
    f = {"left": left, "right": right, "hunks": hunks, "lang": "java"}
    assert push.without_imports(f) == (1, 1)
    assert push.without_imports({**f, "hunks": hunks[:1]}) == (0, 0)
    got = node("""
      const { align, changes, foldImports, splitLines } = await import(%s);
      const [l, r] = [%s, %s].map(splitLines);
      const rows = foldImports(align(l.length, r.length, %s), l, r, "java");
      console.log(JSON.stringify([changes(rows).map((i) => rows[i].r), rows.filter((x) => x.fold !== undefined).map((x) => x.r), rows.filter((x) => x.quiet).map((x) => x.r)]));
    """ % (json.dumps((HERE / "static/rows.js").as_uri()), json.dumps(left), json.dumps(right), json.dumps(hunks)))
    assert got == [[8], [3, 4, 5], [6]]


CASES = json.loads((HERE / "tests/rows_cases.json").read_text())


def test_the_shared_cases_hold_for_the_page_and_push():
    """rows_cases.json is answered by rows.js and edit.js here and by the IntelliJ viewer's ViewerCasesTest."""
    got = node("""
      import { align, importLines, foldImports, changes, wordDiff, follows, moved, splitLines } from %s;
      import { editHunks, lineDiff } from %s;
      const c = %s;
      process.stdout.write(JSON.stringify({
        align: c.align.map((k) => align(k.left, k.right, k.hunks).map((r) => [r.l, r.r, r.t])),
        imports: c.imports.map((k) => [...importLines(k.lines, k.lang)].sort((a, b) => a - b)),
        folds: c.folds.map((k) => {
          const l = splitLines(k.left), r = splitLines(k.right), rows = foldImports(align(l.length, r.length, k.hunks), l, r, k.lang);
          return [rows.map((x) => (x.fold === undefined ? null : x.fold)), changes(rows), rows.flatMap((x, i) => (x.quiet ? [i] : []))];
        }),
        words: c.words.map((k) => wordDiff(k.a, k.b)),
        follows: c.follows.map((k) => follows(k.was, k.now, k.line)),
        moved: c.moved.map((k) => moved(k.lines, k.line, k.was === null ? undefined : k.was)),
        editHunks: c.editHunks.map((k) => editHunks(k.hunks, k.left, k.after, k.at, k.removed, k.lines.length)),
        lineDiff: c.lineDiff.map((k) => lineDiff(k.a, k.b)),
      }));
    """ % (json.dumps((HERE / "static/rows.js").as_uri()), json.dumps((HERE / "static/edit.js").as_uri()), json.dumps(CASES)))
    assert got["align"] == [k["rows"] for k in CASES["align"]]
    assert got["imports"] == [k["lines_that_import"] for k in CASES["imports"]]
    assert got["folds"] == [[k["fold"], k["changes"], k["quiet_rows"]] for k in CASES["folds"]]
    assert got["words"] == [k["marks"] for k in CASES["words"]]
    assert got["follows"] == [k["to"] for k in CASES["follows"]]
    assert got["moved"] == [k["to"] for k in CASES["moved"]]
    assert got["editHunks"] == [k["to"] for k in CASES["editHunks"]]
    assert got["lineDiff"] == [k["hunks"] for k in CASES["lineDiff"]]
    for k in CASES["imports"]:
        assert sorted(push.import_lines(k["lines"], k["lang"])) == k["lines_that_import"], k["lang"]
    for k in CASES["folds"]:
        f = {"left": k["left"], "right": k["right"], "hunks": k["hunks"], "lang": k["lang"]}
        assert push.without_imports(f) == (k["gone"], k["add"]), k["name"]
    assert {p: push.language(p) for p in CASES["languages"]} == CASES["languages"]
    ruled = {"src/File." + ext for ext, lang in push.LANGS.items() if lang in push.IMPORTS}
    assert ruled <= set(CASES["languages"]), "every extension with an import rule is a case, so the viewer knows it too"


def test_a_place_is_checked_against_the_diff_before_the_page_moves(monkeypatch):
    from skills.web_diff import point
    files = [{"path": p, "id": "file:%d" % i, "status": "M"} for i, p in enumerate(["a/Shop.java", "b/Shop.java", "b/Cart.java"])]
    store, sent = {"__files__": {"files": files}} | {f["id"]: {"left": "old\n", "right": "one\ntwo\nthree\n"} for f in files}, []
    monkeypatch.setattr(point.wc, "get_item", lambda sid, anchor, **_: {"body": store[anchor]})
    monkeypatch.setattr(point.wc, "put_items", lambda sid, items, **_: sent.append(items["__point__"]))
    assert point.point("s", "Cart.java:2-3") == "2  two\n3  three"
    assert {k: sent[0][k] for k in ("path", "side", "line", "last")} == {"path": "b/Cart.java", "side": "r", "line": 2, "last": 3}
    assert point.point("s", "b/Shop.java:1", left=True) == "1  old"
    for wrong in ("Shop.java:1", "None.java:1", "Cart.java:9", "Cart.java:3-2", "Cart.java"):
        with pytest.raises(ValueError):
            point.point("s", wrong)
    assert len(sent) == 2


def test_a_page_address_with_a_place_names_the_session_and_the_place():
    # A link Claude wrote in a reply, clicked in the terminal, is handed to web_diff.point as it is.
    from skills.web_diff import point
    assert point.from_address("https://box.example/s/261227-101500-ab12/#Cart.java:12-20") == ("261227-101500-ab12", "Cart.java:12-20")
    assert point.from_address("http://box.example:3080/s/s1/#b/My%20Cart.java:4~") == ("s1", "b/My Cart.java:4")
    for wrong in ("https://box.example/s/s1/", "https://box.example/x/s1/#Cart.java:1", "Cart.java:1"):
        assert point.from_address(wrong) is None


def test_the_place_of_the_reader_is_printed_with_its_lines(monkeypatch):
    from skills.web_diff import here
    store = {"__files__": {"files": [{"path": "b/Cart.java", "id": "file:0", "status": "M"}]}, "file:0": {"left": "old\n", "right": "one\ntwo\nthree\n"}}
    monkeypatch.setattr(here.wc, "get_item", lambda sid, anchor, **_: {"body": store[anchor]} if anchor in store else None)
    monkeypatch.setattr(here.time, "time", lambda: 105)
    with pytest.raises(ValueError):
        here.here("s")
    at = {"path": "b/Cart.java", "side": "r", "line": 2, "last": 3, "text": "two\nthree", "at": 100}
    store["__here__"] = at
    assert here.here("s") == "b/Cart.java:2-3 (new side, 5 s ago)\n2  two\n3  three"
    store["__here__"] = at | {"last": 2, "text": "wo"}
    assert here.here("s").endswith("2  two\nselected: wo")
    store["__here__"] = at | {"line": 0, "last": 0, "side": "", "text": ""}
    assert here.here("s").endswith("no line chosen")

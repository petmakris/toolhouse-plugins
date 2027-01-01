"""Session names (sessions_name): an unnamed interactive session is asked to name itself, `sessions name` sets the name,
the hook hands it to Claude Code as `sessionTitle`, and a name the user gave is never touched."""
import io
import json
import os
import subprocess

import pytest

import sessions_name as fn
from sessions_testkit import ROOT, world  # noqa: F401 - the fixture

SID = "11111111-2222-3333-4444-555555555555"
CLI = {"CLAUDE_CODE_ENTRYPOINT": "cli"}


def transcript(world, sid=SID, title=None, by=None):  # noqa: F811
    d = os.path.join(world.home, ".claude", "projects", "-work")
    os.makedirs(d, exist_ok=True)
    tp = os.path.join(d, sid + ".jsonl")
    open(tp, "a").close()
    if title:
        os.makedirs(os.path.join(d, sid), exist_ok=True)
        with open(os.path.join(d, sid, "custom-title.json"), "w") as f:
            json.dump({"customTitle": title, "by": by}, f)
    return tp


def prompt(tp, environ=CLI, sid=SID, **extra):
    hook = {"session_id": sid, "transcript_path": tp, "hook_event_name": "UserPromptSubmit", "prompt": "x", **extra}
    out = fn.hook_output(hook, dict(environ))
    return (out or {}).get("hookSpecificOutput") or {}


def test_an_unnamed_interactive_session_is_asked_on_its_third_sixth_and_ninth_prompts_only(world):  # noqa: F811
    tp = transcript(world)
    asked = [n for n in range(1, 20) if "additionalContext" in prompt(tp)]
    assert asked == [3, 6, 9]
    assert "sessions\" name" in fn.ASK


def test_a_background_or_headless_session_is_never_asked(world):  # noqa: F811
    tp = transcript(world)
    for env in ({"CLAUDE_CODE_ENTRYPOINT": "sdk-cli"}, {}):
        assert not any(prompt(tp, environ=env, sid=SID[:-1] + str(i)) for i in range(8))


def test_sessions_name_is_handed_over_at_the_next_prompt_once(world, monkeypatch):  # noqa: F811
    tp = transcript(world)
    monkeypatch.setenv("CLAUDE_CODE_SESSION_ID", SID)
    assert "lungo-own-repo" in fn.name_session("lungo-own-repo")
    out = prompt(tp)
    assert out == {"sessionTitle": "lungo-own-repo", "hookEventName": "UserPromptSubmit"}
    transcript(world, title="lungo-own-repo", by="hook")  # what Claude Code writes after it
    assert prompt(tp) == {}


def test_a_named_session_is_not_asked_and_a_hook_name_is_rechecked_once(world):  # noqa: F811
    tp = transcript(world, title="atlas-deck", by="hook")
    got = {n: prompt(tp) for n in range(1, 30)}
    assert [n for n, o in got.items() if o] == [fn.RECHECK_AT]
    assert "atlas-deck" in got[fn.RECHECK_AT]["additionalContext"]


def test_a_name_the_user_gave_is_never_rechecked(world):  # noqa: F811
    tp = transcript(world, title="my-own-name", by="user")
    assert not any(prompt(tp) for _ in range(30))


def test_session_title_in_the_input_counts_as_a_name(world):  # noqa: F811
    tp = transcript(world)
    assert not any(prompt(tp, session_title="given") for _ in range(8))


@pytest.mark.parametrize("bad", ["", "ab", "a/b", "x@y", "w " * 40, "one two three four five six seven eight nine"])
def test_a_bad_name_is_refused(world, monkeypatch, bad):  # noqa: F811
    monkeypatch.setenv("CLAUDE_CODE_SESSION_ID", SID)
    with pytest.raises(fn.SessionNameError):
        fn.name_session(bad)


def test_sessions_name_outside_a_session_is_refused(world, monkeypatch):  # noqa: F811
    monkeypatch.delenv("CLAUDE_CODE_SESSION_ID", raising=False)
    with pytest.raises(fn.SessionNameError):
        fn.name_session("some-name")


def test_the_hook_never_fails_a_prompt(world):  # noqa: F811
    assert fn.hook_main(io.StringIO("not json"), dict(CLI)) == 0
    assert fn.hook_main(io.StringIO(json.dumps({"session_id": "../../etc"})), dict(CLI)) == 0
    r = subprocess.run(["sh", os.path.join(ROOT, "hooks", "name.sh")], input="{}", capture_output=True, text=True,
                       timeout=10, env={**os.environ, "SESSIONS_NO_NAME": "1"})
    assert (r.returncode, r.stdout) == (0, "")


def test_claude_codes_own_title_is_replaced_from_the_next_prompt(world):  # noqa: F811
    tp = transcript(world, title="I have many questions. First of all (Branch)", by="auto")
    asked = [n for n in range(1, 12) if "additionalContext" in prompt(tp, session_title="I have many questions")]
    assert asked == [1, 4, 7]


def test_an_old_session_with_claude_codes_own_title_is_asked_at_its_next_prompt(world):  # noqa: F811
    tp = transcript(world, title="Branched session (Branch)", by="auto")
    fn.save(SID, {"prompts": 54})
    assert "additionalContext" in prompt(tp)


def test_once_named_an_auto_titled_session_is_not_asked_again(world, monkeypatch):  # noqa: F811
    tp = transcript(world, title="Branched session (Branch)", by="auto")
    assert "additionalContext" in prompt(tp)
    monkeypatch.setenv("CLAUDE_CODE_SESSION_ID", SID)
    fn.name_session("stage-world-ideas")
    assert prompt(tp)["sessionTitle"] == "stage-world-ideas"
    transcript(world, title="stage-world-ideas", by="hook")
    assert not any("additionalContext" in prompt(tp) for _ in range(10))


def test_the_ask_names_this_plugins_own_command_by_its_full_path(world):  # noqa: F811
    assert '"%s" name' % os.path.join(ROOT, "bin", "sessions") in fn.ASK
    assert '"%s" name' % os.path.join(ROOT, "bin", "sessions") in fn.RECHECK
    assert os.access(fn.SESSIONS, os.X_OK)


def _shim(world, plugin):  # noqa: F811
    import sessions_doctor as fd
    d = os.path.join(world.home, ".local", "bin")
    os.makedirs(d, exist_ok=True)
    p = os.path.join(d, "sessions")
    with open(p, "w") as f:
        f.write(fd.shim_text(plugin))
    return p


def _plugin(world, version):  # noqa: F811
    d = os.path.join(world.home, "cache", "sessions", version)
    os.makedirs(os.path.join(d, ".claude-plugin"), exist_ok=True)
    os.makedirs(os.path.join(d, "bin"), exist_ok=True)
    with open(os.path.join(d, ".claude-plugin", "plugin.json"), "w") as f:
        json.dump({"version": version}, f)
    b = os.path.join(d, "bin", "sessions")
    open(b, "w").close()
    os.chmod(b, 0o755)
    return d


def test_the_hook_points_an_older_sessions_command_at_this_plugin(world):  # noqa: F811
    import sessions_doctor as fd
    p = _shim(world, _plugin(world, "0.0.1"))
    fn.hook_main(io.StringIO(json.dumps({"session_id": SID})), {"SESSIONS_NO_NAME": "1"})
    assert open(p).read() == fd.shim_text()


def test_the_hook_leaves_a_newer_sessions_command_and_another_program_alone(world):  # noqa: F811
    newer = _shim(world, _plugin(world, "99.0.0"))
    before = open(newer).read()
    fn.hook_main(io.StringIO("{}"), dict(CLI))
    assert open(newer).read() == before
    with open(newer, "w") as f:
        f.write("#!/bin/sh\necho mine\n")
    fn.hook_main(io.StringIO("{}"), dict(CLI))
    assert open(newer).read() == "#!/bin/sh\necho mine\n"


def test_the_hook_repoints_a_sessions_command_whose_plugin_is_gone(world):  # noqa: F811
    import sessions_doctor as fd
    p = _shim(world, os.path.join(world.home, "cache", "sessions", "gone"))
    fn.hook_main(io.StringIO("{}"), dict(CLI))
    assert open(p).read() == fd.shim_text()


def test_a_name_chosen_before_the_user_renamed_never_replaces_the_users_name(world, monkeypatch):  # noqa: F811
    tp = transcript(world)
    monkeypatch.setenv("CLAUDE_CODE_SESSION_ID", SID)
    fn.name_session("claude-picked-name")
    transcript(world, title="my own name", by="user")  # /rename between the verb and the next prompt
    assert prompt(tp) == {}
    fn.name_session("claude-picked-again")
    assert prompt(tp, session_title="my own name") == {}  # the same when the title comes in the hook input


def test_the_name_verb_says_so_when_naming_is_off(world, monkeypatch):  # noqa: F811
    monkeypatch.setenv("CLAUDE_CODE_SESSION_ID", SID)
    with pytest.raises(fn.SessionNameError, match="naming is off"):
        fn.name_session("manual-name-with-naming-off", {"SESSIONS_NO_NAME": "1", "CLAUDE_CODE_SESSION_ID": SID})
    assert not os.path.exists(fn.state_path(SID))

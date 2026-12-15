from skills.walkthrough import steps as steps_module


def good_doc():
    return {
        "question": "how to add a rule on lending",
        "kind": "explain",
        "generated_ts": 1767225600,
        "steps": [
            {"id": 1, "title": "Where lending starts", "file": "src/Desk.java",
             "line": 42, "snippet": "return desk.lend(id);",
             "role": "context", "markdown": "The desk screen."},
            {"id": 2, "title": "The rules gate", "file": "src/Rules.java",
             "line": 114, "snippet": "var problems = rules.check(member);",
             "role": "seam", "markdown": "Every lending rule runs here."},
        ],
    }


def test_valid_doc_has_no_errors():
    assert steps_module.validate(good_doc()) == []


def test_rejects_missing_snippet():
    doc = good_doc()
    del doc["steps"][0]["snippet"]
    errors = steps_module.validate(doc)
    assert any("snippet" in e for e in errors)


def test_rejects_blank_snippet():
    doc = good_doc()
    doc["steps"][0]["snippet"] = "   "
    assert any("snippet" in e for e in steps_module.validate(doc))


def test_rejects_non_positive_line():
    doc = good_doc()
    doc["steps"][1]["line"] = 0
    assert any("line" in e for e in steps_module.validate(doc))


def test_rejects_unknown_role():
    doc = good_doc()
    doc["steps"][0]["role"] = "wishful"
    assert any("role" in e for e in steps_module.validate(doc))


def test_rejects_duplicate_ids():
    doc = good_doc()
    doc["steps"][1]["id"] = 1
    assert any("duplicate" in e for e in steps_module.validate(doc))


def test_rejects_absolute_or_escaping_paths():
    doc = good_doc()
    doc["steps"][0]["file"] = "/etc/passwd"
    assert any("file" in e for e in steps_module.validate(doc))
    doc["steps"][0]["file"] = "../secrets.txt"
    assert any("file" in e for e in steps_module.validate(doc))


def test_rejects_empty_step_list():
    doc = good_doc()
    doc["steps"] = []
    assert any("at least" in e for e in steps_module.validate(doc))


def test_rejects_bad_kind():
    doc = good_doc()
    doc["kind"] = "vibes"
    assert any("kind" in e for e in steps_module.validate(doc))


def test_a_list_where_a_word_belongs_is_a_problem_and_not_a_crash():
    doc = good_doc()
    doc["kind"] = ["explain"]
    doc["steps"][0]["role"] = ["seam"]
    errors = steps_module.validate(doc)
    assert any("kind" in e for e in errors) and any("role" in e for e in errors)

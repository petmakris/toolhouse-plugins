# icons

A Claude Code plugin (`icons@toolhouse`): the `icons` program, its `/icons` skill and the
picker page. Split out of claude-annotate on 9 December 2026 with `skills/icons/` and `bin/icons` unchanged in layout,
because the code imports `skills.icons...`.

- **Public plugin.** No machine, host, company or account names in code, tests, docs or pictures. The page and its tests
  use `studio` for a home machine's name. `test_licences.py` guards pictures, catalogs and names under `skills/icons/`.
- **The pictures are not here.** The library is a separate private git repository, found through
  `~/.config/icons/config.json` (`ICONS_CONFIG`): `library`, `home`, `remote_library`, `remote_cli`. Nothing here
  assumes which machine is home; `forward.py` and `library.py` read it.
- **One daemon client:** `from webcompanion import api as wc`, run under `uv` (the PEP 723 header of
  `skills/icons/icons.py` says `webcompanion>=1.16.1`; `bin/icons` runs that file with `uv run --script`). The tests need `webcompanion>=1.16.1` (`requirements-test.txt`), whose stand-in page (`webcompanion.testing.DOM_SHIM`) they run on; never set that floor below the header's.
- **Stdlib plus the daemon client, Python 3.9+.** Image verbs re-run themselves under
  `uv run --python 3.12 --with pillow==11.3.0 --with numpy==2.0.2`.
- Three ties keep copies together: `contract/golden-search.json` (the scorer, also run by the page), `contract/samples/`
  (every verb's `--json` answer; after changing one run
  `uv run --with pytest --with pillow==11.3.0 --with numpy==2.0.2 python -m skills.icons.contract.make_samples`)
  and the fixture library. `skills/icons/static/` and `tests/icons_page.test.mjs` change together.
- `version` lives only in `.claude-plugin/plugin.json`. `toolhouse release icons` publishes it.
- `install.sh` and `service/` set the program up on this computer (config, `@icon`, the released copy, the worker). `.gitattributes` keeps them out of the plugin.
- `icons install` links `~/.local/bin/icons` to this checkout's `bin/icons` (a plugin update moves the cache folder:
  run it again).

Tests: `uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q` (4 workers; `-n 0` for
serial). `toolhouse test icons` runs it with an empty HOME.

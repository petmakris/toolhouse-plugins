# talk

**Talk is Claude sharing its screen with you. Claude finds things, shows them on the stage while it speaks, and you ask out loud to see more, as you would with a colleague at your desk. Voice and pictures together carry far more than text in a terminal, so when you want to explore something, compare options or be shown what Claude found, start a call before a page or a long reply.**

## Requirements

- **`uv` on your `PATH`** (`brew install uv`, or `curl -LsSf https://astral.sh/uv/install.sh | sh`).
  Every skill that talks to the webcompanion daemon runs under `uv`, which
  fetches the `webcompanion` package on first use and caches it. Python 3.9 or
  newer, which `uv` finds or fetches.
- **`python3` on your `PATH`, version 3.9 or newer,** for the helpers that do
  not touch the daemon (slides, spotlight). They use the standard library only;
  there is nothing to `pip install`.
- **`bash` and `curl`** (both ship with macOS and every mainstream Linux).
- **macOS or Linux.** Windows is not supported.
- **`node`** for the boards' layout engine; without it a simpler layout is drawn.
- **Python 3.11 or newer for `/talk`** (uv fetches it) and an Azure Speech key.

## Install

    /plugin marketplace add petmakris/toolhouse-plugins
    /plugin install talk@toolhouse

A skill is invoked as `talk:<skill>`; the short form (`/talk`) works while no other plugin has a skill of that name. `/config` holds the plugin's settings.

The skills push to the **webcompanion daemon**, an always-on service of its own: `uv tool install webcompanion && webcompanion install-service`.

## Use

`/talk` opens a call page. Press Talk, speak, check the words and press Send;
the answer is read aloud, the word being said lights up, and the board beside
it lights the step, the side or the lines at the moment they are spoken. It
needs uv, Python 3.11+ and an Azure Speech key (on Linux, `TALK_SPEECH=local`
speaks on the machine itself instead).

![A talk answer: a sequence lights step by step, then a before-and-after board, a code board and the key points](docs/img/ca-05.webp)

Talk also works with no session open. Open Talk's own address, press the
microphone or type, and Talk makes a note and runs Claude for it. **Refine**
turns rough words into a prompt, and **Start work** opens a new note in one of
your projects with it. Every call is a note kept in a folder on the computer, and
the Notes page lists them. A persona (a named answerer that lives in another
service, set with `talk_personas`) can answer a note instead of Claude.

**Hands-free** keeps the microphone open for one call, with the screen on. In
**Meeting** mode, on a Mac with macOS 15 or later, the Mac's own ears hear the
room and the sound the Mac plays. Talk answers when someone calls it by name
(and to a follow-up question right after its answer), and keeps short notes. Setup is in `native/README.md`. The
**Listening log** button lists every sound Talk heard and what it did with it, and
Settings has a **Speech service** card that says which key speaks and who pays.
Talk has an app icon and a web manifest, so a browser can add it to the home screen.

`/stage` keeps one page of boards in front of you while Claude works: code with
lines lit, a deck, a table, a sequence, a running app. Each `stage show` adds a
board in seconds. Save a file and its board reloads, with a dot that says it
changed.

![Four stage show commands fill the page with boards; a deck file is edited and its board comes back reloaded](docs/img/ca-06.webp)


## License

MIT

// The page's own words, in English only (16 December 2026: the page no longer follows the language spoken; Greek stays a
// language to speak in, never the page's). One table and t(key, vars): the words of the page are looked up here, never written
// where they are shown. applyLang() puts them into the markup that carries data-t (text), data-t-aria (aria-label), data-t-tip
// (the tooltip), data-t-title and data-t-ph (placeholder). What the server and the answers say is not here: it is the answer's
// own language. Placeholders are {name}; a count has a key with .one and .other (tn).
const I18N = {
  en: {
    "narr.title": "Narrating {title}", "narr.part": "Part {n} of {parts}", "narr.stop": "Stop", "narr.back": "Previous step", "narr.next": "Next step", "narr.name": "Narration",
    "s.playanyway": "Play",
    "set.display": "Display",
    "set.focusonly": "Listen only while this tab is in front",
    "panel.hide": "Hide the conversation", "k.panel": "Hide or show the conversation", "pill.name": "The call", "pill.chat": "Show the conversation", "pill.mic": "{state}. Press to talk", "walk.name": "The walk", "walk.step": "Step {n}", "walk.count": "Step {n}",
    "walk.prev": "Hear the previous step", "walk.next": "Next step", "walk.auto": "Play on by itself", "walk.autooff": "Stop playing on", "cell.s.needs": "Something waits for you", "cell.s.idle": "Microphone off",
    "hf.label": "Hands-free", "hf.title": "Hands-free: listen again after each answer", "hf.leave": "Stop", "hf.mute": "Mute", "hf.unmute": "Unmute", "hf.s.muted": "Muted", "hf.awake": "The screen stays on while hands-free is on.",
    "hf.nolock": "This browser would not keep the screen on, so it may turn off.", "hf.nowords": "Say what you need.", "hf.nomic": "Hands-free is off. {why}",
    "hf.ended": "Hands-free is off. {why}", "hf.announce.on": "Hands-free is on. Speak when you like.", "hf.announce.off": "Hands-free is off.",
    "hf.s.listening": "Listening", "hf.s.hearing": "Hearing you", "hf.s.thinking": "Thinking", "hf.s.speaking": "Speaking", "hf.s.paused": "Paused",
    "hf.modes": "How hands-free listens", "hf.mode.only_me": "On my own", "hf.when": "What gets an answer", "hf.when.any": "Anything for me", "hf.when.named": "Starts with Claude",
    "hf.cap.named": "Only a sentence that starts with \u201cClaude\u201d gets an answer, and so does a reply just after an answer. The rest is held back.", "hf.mode.meeting": "Meeting", "hf.change": "Change how hands-free listens",
    "hf.cap.only_me": "For when you are on your own: walking, at the gym, at a desk. This device\u2019s microphone listens, and Claude holds back what was not meant for it.",
    "hf.cap.meeting": "The Mac listens to the room and the call. Claude keeps notes and answers when someone starts with “Claude”.",
    "hf.line.meeting": "Meeting · answers to “Claude” · {n} min", "hf.line.paused": "Meeting · paused · say “Claude, listen again”",
    "hf.nomeeting": "Meeting did not start. {why}", "hf.announce.meeting": "Meeting is on. Claude is listening to the room.",
    "hf.full": "Full screen", "hf.unfull": "Leave full screen", "hf.nofull": "The browser would not go full screen. {why}", "hf.held": "Heard, not sent", "hf.sendany": "Send it anyway", "hf.sendfail": "It was not sent: {why}",
    "s.settled": "Settled by the room, so it is not said aloud.", "mt.title": "Meeting", "mt.live": "Claude is listening · {n} min", "mt.paused": "Paused · {n} min", "mt.notes": "Notes of the meeting",
    "mt.none": "Nothing worth keeping has been said yet.", "mt.heard": "Heard in the room", "mt.askedat": "Asked at {time}",
    "set.hfcover": "Dark cover while hands-free",
    "trouble.hear": "Your recording was not turned into words: {why}", "trouble.again": "Try again",
    "trouble.voice": "The voice was not made: {why}", "trouble.voice.fix": "Make the voice again",
    "set.end.title": "When I stop talking",
    "set.end.send": "Send on pause",
    "set.end.stop": "Stop on pause",
    "set.end.manual": "Manual",
    "set.delay.send": "Pause before sending",
    "set.delay.stop": "Stop listening after a pause",
    "set.delay": "Pause",
    "set.delay.def": "5 s · default",
    "set.how": "To talk",
    "set.how.tap": "Tap to start and stop",
    "set.how.space": "Hold Space",
    "set.how.mic": "Hold the mic",
    "end.help.send": "After a pause your turn is sent. A ring counts down on the field; any sound or a tap on the ring keeps the turn open.",
    "end.help.stop": "A pause only closes the microphone. Your words stay in the field until you press Send or Return.",
    "end.help.tap": "The microphone opens when you tap it and closes when you tap it again. No pause ever ends or sends anything.",
    "end.help.space": "Hold Space anywhere on the page while the field is empty. Letting go stops the microphone; it never sends.",
    "end.help.mic": "Press and hold the microphone; let go to stop. Slide up to lock it open for a long thought, then tap it to stop.",
    "ring.aria": "Keep going: sending in {n} seconds",
    "ring.keep": "Still listening · nothing was sent",
    "lock.hint": "Slide up to lock",
    "rec.stop": "Listening · I stop after {n} s of quiet",
    "rec.manual": "Recording · press Stop and every word stays",
    "rec.space": "Listening while you hold Space · let go to stop",
    "rec.hold": "Listening while you hold · let go to stop",
    "rec.locked": "Locked · tap the mic to stop",
    "rec.stopped.pause": "Stopped listening · your words wait. Tap the mic to add more.",
    "rec.stopped": "Stopped · check the words, then Send",
    "cv.stop": "Stop",
    "cv.stop.sub": "Press to stop",
    "cv.start.manual": "Talk",
    "cv.start.manual.sub": "Press to start, press again to stop",
    "cv.start.space": "Talk",
    "cv.start.space.sub": "Hold Space to talk",
    "cv.start.mic": "Talk",
    "cv.start.mic.sub": "Hold to talk",
    "k.hold": "Hold to talk (Manual, Hold Space)",
    "k.keep": "Keep going: cancel the countdown, or discard a recording",
    "keys.sendwith": "Send with",
    "keys.ret": "Return",
    "keys.cmdret": "⌘ Return",
    "keys.sendnote": "Return sends from anywhere on the page while words wait, not only inside the field. Choose ⌘ Return to keep Return as a new line.",
    "ring.note": "Sending in {n} s · speak or tap the ring to keep going · Return sends now",
    "cv.start.stop": "Talk", "cv.start.stop.sub": "Press, speak, then pause",
    "set.listen": "Listening",
    "set.done": "Done",
    // the page
    "skip.links": "Skip links", "skip.message": "Skip to the message", "skip.player": "Skip to the player", "skip.boardtext": "Read the board as text", "boardtext.name": "The board as text", "boardtext.none": "No board is on the stage.", "boardtext.empty": "This board has no text.",
    "stage.title": "Stage", "stage.loading": "Loading the stage…", "stage.failed": "The stage did not load.", "stage.reload": "Reload stage",
    "mode.name": "What the call shows", "mode.stage": "Stage", "mode.conv": "Conversation",
    "stage.open": "Open in a new tab", "stage.none": "The stage is not available for this call.", "stage.note": "Nothing on the stage yet.",
    "panel.name": "The call", "panel.resize": "Resize the panel", "panel.drag": "Drag to resize",
    "hl.tag.mic": "MIC", "hl.tag.pc": "PC", "hl.who.notsure": "Not sure", "hl.who.you": "You", "hl.pop.q": "Who is {label}?", "hl.pop.last": "Last said: “{text}”",
    "hl.pop.new": "+ New name", "hl.pop.ph": "Name", "hl.pop.hint": "Picking a name already used means the same person.", "hl.pop.no": "Not now", "hl.pop.save": "Save",
    "hl.pop.fail": "The name was not saved: {why}",
    "hl.name": "Listening log", "hl.show": "Show", "hl.f.all": "All", "hl.f.reached": "Reached", "hl.f.dropped": "Dropped",
    "hl.c.time": "Time", "hl.c.from": "Who", "hl.c.words": "What was heard", "hl.c.verdict": "Verdict", "hl.c.why": "Why", "hl.c.conf": "Conf.",
    "hl.mic": "Mic", "hl.computer": "Computer", "hl.nowords": "Sound, no words", "hl.nowords.s": "Sound, no words · {s} s",
    "hl.empty": "Nothing has been heard yet.", "hl.fail": "The listening log could not be read.", "hl.conf": "Confidence {n}%",
    "hl.v.call": "Called", "hl.v.addition": "Addition", "hl.v.followup": "Follow-up", "hl.v.sent": "Sent", "hl.v.heard": "Kept",
    "hl.v.command": "Command", "hl.v.window": "Window", "hl.v.held": "Held", "hl.v.echo": "Echo", "hl.v.dropped": "Dropped", "hl.v.paused": "Paused",
    "hl.v.skipped": "Skipped", "hl.v.nowords": "No words", "hl.v.backchannel": "Backchannel", "hl.v.ignored": "Ignored", "hl.v.lost": "Lost", "hl.v.answer": "Answer",
    "head.settings": "Settings", "close": "Close", "retry": "Retry",
    "player.play": "Play",
    "player.seek": "Position in the answer",
    "list.conversation": "Conversation", "wait.name": "Your question is being answered", "list.empty": "Nothing has been said yet.",
    "foot.jump": "Back to the word being said", "foot.stop": "The answer asks", "foot.compose": "Talk or type",
    "foot.type": "Type a message", "foot.send": "Send",
    "foot.done": "Done", "foot.talk": "Talk",
    "hint.keys.aria": "Keyboard shortcuts",
    // settings
    "set.screen": "Text size", "set.desk": "Desk", "set.tv": "TV", "set.panel": "Panel", "set.panel.where": "Where the panel sits", "set.left": "Left",
    "set.right": "Right", "set.theme": "Appearance", "set.light": "Light", "set.dark": "Dark", "set.system": "Auto", "set.voice": "Voice",
    "set.lang": "Language", "set.lang.aria": "Language I speak", "set.speed": "Speed", "set.autoplay": "Play new answers by themselves",
    "set.follow": "Stage follows the voice", "set.keys": "Keyboard shortcuts", "set.subtitles": "Subtitles under the stage",
    "acct.title": "Speech service", "acct.billed": "Billed to: {who}", "acct.billed.none": "Billed to: not said", "acct.key": "Key: vault {key}", "acct.own": " · used only by Talk",
    "acct.shared": "Shared with {names}. Talk's use is on that bill.", "acct.unknown": "Not described: the service was started without TALK_SPEECH_ACCOUNT",
    "set.end": "End call", "set.close": "Close", "lang.auto": "Detect", "lang.en": "English", "lang.el": "Greek",
    "voice.cloud": "a cloud voice: quick to start, billed per character", "voice.local": "A voice made on this computer: free, a little slower to start",
    "voice.failed": "The voice was not changed.", "voice.hear": "Hear {name}", "voice.sample": "The sample did not play.",
    "http": "HTTP {code}",
    "speed.say": "Voice speed {x}×",
    // keys
    "keys.title": "Keyboard shortcuts",
    "keys.note": "Every key has a button. Letters go to the message field, so the shortcuts use Alt.",
    "g.listen": "Listening", "g.move": "Moving around", "g.talk": "Talking",
    "k.play": "Play or pause the answer", "k.sentence": "Back or forward one sentence", "k.buildup": "On a build-up: the main button, then the step before or after", "k.speed": "Next voice speed",
    "k.message": "Go to the message field", "k.player": "Go to the player", "k.voice": "Follow the voice again", "k.keys": "Show this list",
    "k.close": "Close the open window", "k.send": "Send what is waiting", "k.newline": "New line in the message", "k.talk": "Talk, or Stop while recording",
    // talking
    "lip.name": "Camera check", "set.bg": "Background", "set.bg.mist": "Mist", "set.bg.mistlit": "Mist, lit", "set.bg.haze": "Haze", "set.bg.frost": "Frost", "set.bg.snow": "Snow", "set.bg.slate": "Slate", "set.bg.slatelit": "Slate, lit", "set.bg.storm": "Storm", "set.bg.night": "Night", "set.bg.plain": "Plain", "cam.title": "Camera", "cam.close": "Close", "cam.open": "Camera", "cam.off": "The camera is off. Press the switch below to turn it on.", "cam.hint": "Only your moving mouth counts while the camera sees your face.", "lip.failed": "The camera check could not start: {why}",
    "lip.cap.off": "Camera off", "lip.cap.paused": "Paused", "lip.cap.starting": "Starting", "lip.cap.noface": "Not used", "lip.cap.still": "Quiet", "lip.cap.talking": "Talking", "lip.cap.dropped": "Dropped",
    "lip.tip.off": "Camera check: only my moving mouth counts. Press to turn it on.", "lip.tip.last": "You used the camera check last time. Press to turn it on.",
    "lip.tip.paused": "Paused while the microphone is muted or off. Press to turn the camera check off.", "lip.tip.starting": "Starting the camera…",
    "lip.tip.noface": "No face in the picture: the camera is not used and speech works as usual.", "lip.tip.still": "Your mouth is still: other sounds are dropped.",
    "lip.tip.talking": "Your mouth is moving: your words count.", "lip.tip.dropped": "Dropped: a sound came while your mouth was shut.",
    "lip.count.one": "{n} sound dropped in this call", "lip.count.other": "{n} sounds dropped in this call", "cv.start": "Start talking", "cv.start.sub": "Press once, then just speak", "cv.on": "Listening", "cv.on.sub": "Pause to send · press to mute", "cv.muted": "Muted", "cv.muted.sub": "Press to talk again",
    "mic.listen": "Listen", "mic.start": "Start listening", "mic.here": "Listen here", "mic.unmute": "Unmute", "mic.mute": "Mute",
    "mic.unavailable": "This page cannot reach a microphone. Open it over https or on localhost.", "mic.none": "No microphone: {why}",
    "mic.lost": "The microphone was lost. Press the mic to listen again.", "mic.asleep": "Asleep after 10 minutes of quiet. Press the mic to listen.",
    "send.http": "Sending failed: HTTP {code}", "send.failed": "Sending failed: {why}", "send.restarting": "the talk server is restarting",
    "send.reconnect": "Reconnecting… your recording is kept and will be written out.",
    "heard.how": " in {s} s of recording",
    "heard.dead": "Nothing was heard{how}: the microphone gave almost no signal. Check that it is switched on and not muted, then try again.",
    "heard.faint": "Nothing was heard{how}, though the microphone picked up some sound. Try again a little closer to it.",
    "turn.nosound": "No sound heard",
    "ph.wait": "Add to your question", "ph.on": "Listening · pause to send, or type", "ph.muted": "Muted · press the microphone to talk", "ph.talk": "Message", "ph.ask": "Ask {who}",
    "live.nocatch": "Didn't catch that.", "live.slowest": "Already as slow as it goes.", "live.fastest": "Already as fast as it goes.",
    "cmd.done": "Done. That was a command, so it was not sent to Claude.", "cmd.repeat": "Playing it again. Not sent to Claude.", "cmd.nothing": "Nothing to repeat yet. Not sent to Claude.",
    "live.slower": "Slower: {x}×", "live.faster": "Faster: {x}×", "live.taken": "Taken back.", "live.awake": "Listening again.", "w.resting": "Resting: only “start listening” is heard.", "rest.title": "Resting", "rest.say": "Say “start listening”.", "set.mic": "Microphone", "mic.default": "System default", "mic.n": "Microphone {n}",
    // the call's state
    "boards.one": "{n} board", "boards.other": "{n} boards",
    "others.one": "1 other session needs you", "others.other": "{n} other sessions need you",
    "floor.words": "Paused: {who} took the voice.", "floor.another": "another call",
    "ann.arrived": "Answer {n} arrived", "ann.ended": "The call has ended.", "ann.board": "Board: {text}.",
    // the calls
    "c.new.one": "New answer", "c.new.other": "{n} new answers", "c.ended": "Ended", "c.stalled": "Stalled", "c.answering": "Answering",
    "c.talking": "Talking now", "c.waiting": "Waiting for you", "c.listening": "Listening", "c.playing": "Playing",
    "c.here": "Here · {word}", "c.thiscall": "this session · ",
    "c.label": "Sessions: {text}. {words}", "c.newin": "New answer in “{topic}”.", "c.in": "{word} in “{topic}”",
    // the Sessions popover, and the page that starts a session
    "n.waiting": "Waiting for you", "n.thisnote": "This session", "n.here": "Here", "n.all": "All sessions", "n.none": "Nothing is waiting for you.",
    "start.title": "Start a session", "start.who": "Who answers", "start.where": "Where it runs", "start.where.aria": "Where this session runs",
    "start.acct": "Account", "start.acct.aria": "Claude account this session runs on", "start.acct.used": "{pct}% used \u00b7 resets {when}", "start.acct.full": "Full until {when}",
    "start.model": "Model", "start.model.aria": "Claude model this session runs on",
    "start.acct.unknown": "Use not known now", "start.acct.pick": "Pick an account above to start this session.",
    "acctc.name": "This session's account is full", "acctc.full": "{name} is full until {when}.", "acctc.full.now": "{name} is full.",
    "acctc.one": "This session can go on in {other} ({pct}% used). Its conversation moves with it.", "acctc.one.nopct": "This session can go on in {other}. Its conversation moves with it.",
    "acctc.many": "This session can go on in another account. Its conversation moves with it.", "acctc.none": "No other account has room now. This session waits here.",
    "acctc.go": "Go on in {name}", "acctc.used": "{pct}% used", "acctc.failed": "Could not move the session: {why}",
    "start.hint": "Say something or type below to begin.", "start.claude.about": "Reads code, runs tools, does the work",
    "start.persona.about": "Answers in its own way", "start.off": "Cannot answer now: {why}", "start.offnow": "Cannot answer now",
    "start.many": "{n} assistants", "start.m.here": "Always on", "start.m.peer": "Only while it is awake", "start.m.asleep": "Asleep",
    "start.asleep": "{name} is asleep. Pick another place to run this session.", "mchip.title": "Runs on {name}",
    "age.now": "now", "age.m": "{n}m", "age.h": "{n}h", "age.d": "{n}d", "tab.new": "New",
    // the wait card, the list and the stage
    "w.hearing": "Hearing you…",
    "w.suspended": "Click anywhere to start listening.",
    "w.parked.floor": "Listening in another call. Press the mic to listen here.",
    "w.parked.screen": "Listening on another screen. Press the mic to listen here.",
    "w.listening": "Listening. Go ahead.",
    "w.elsewhere": "Playing on another screen.",
    "w.busy": "Turning your words into text…",
    "w.closed": "Closed. You can close this tab.",
    "head.notes": "Sessions", "act.refine": "Refine", "act.send": "Send", "act.group": "What to do with these words",
    "act.copied": "Copied.", "act.copiedattach": "Copied. Paste it in a terminal to continue this session.", "act.copyfail": "Could not copy. Select the words and copy them.", "act.nocall": "The session could not be made: {why}",
    "img.row": "Attach image", "img.strip": "Attached images", "img.remove": "Remove image", "img.drop": "Drop an image to attach it",
    "img.alt": "Attached image", "img.notimage": "Only pictures can be attached: PNG, JPEG, GIF or WebP.", "img.toomany": "At most {n} images go with one message.",
    "img.fail": "Could not send the image: {why}", "img.sending": "Sending the image",
    "tools.name": "Tools", "tools.play": "Play the last answer", "tools.camera": "Camera", "tools.copy": "Copy the message",
    "act.clear": "Clear", "act.cleared": "The message was cleared.", "act.undo": "Undo", "rec.discard": "Discard", "hf.stop": "Stop",
    "player.speaking": "{who} is speaking", "player.hint": "tap a word to jump", "draft": "Draft",
    "drawer.tip": "Swipe up for full screen", "code.copy": "Copy", "code.copied": "Copied",
    "attach.name": "Continue in a terminal", "ask.name": "Claude asks", "act.startwork": "Start work", "act.promptcopy": "Copy",
    "act.started": "Started a session in {folder}.", "act.startfail": "Work did not start: {why}",
    "w.title.notpicked.why": "Not picked up: {why}", "prompt.name": "The refined prompt",
    "note.past": "A past note. Read only.", "note.copytext": "Copy text", "note.copyprompt": "Copy prompt", "note.copyattach": "Copy attach command",
    "note.noprompt": "This note has no prompt.", "note.noattach": "No Claude session answers this note.", "note.notext": "Nothing was said in this note.",
    "note.loadfail": "The note could not be read: {why}", "note.past.session": "A past session. Read only.", "note.loadfail.session": "The session could not be read: {why}", "note.bar": "Copy from this note",
    "w.ended": "The call has ended: {why}. Answers can still be replayed.",
    "w.sent.old": "Sent. The earlier question was answered already.",
    "w.replaced": "Replaced. Claude will answer this one.",
    "w.fail.http": "Sending failed: HTTP {code}",
    "w.fail": "Sending failed: {why}",
    "conn.down": "The call server is not answering. Still trying…", "conn.trying": "Reconnecting to the call…", "conn.back": "Reconnected.",
    "set.endfail": "The call did not end: {why}",
    "w.notsent": "Not sent. Your draft is kept.",
    "w.title.sent": "Sent",
    "w.title.notpicked": "Not picked up",
    "w.title.takenover": "The session has gone: Claude answers here",
    "w.title.working": "Claude is working",
    "w.title.slow": "Taking longer than usual",
    "w.title.silent": "Claude has gone quiet",
    "w.again.one": "Sent again {ago} ago",
    "w.again": "Send again",
    "w.cancel": "Cancel",
    "w.late": "Too late: Claude already answered it.",
    "w.back.some": "Took back {n} of {m} questions. Claude has picked up the rest. Your words are back in the box.",
    "w.cancelled.many": "Cancelled {n} questions. Your words are back in the box, in order.",
    "w.tookback.many": "Took back {n} questions. Your words are back in the box, in order.",
    "w.cancelled.one": "Cancelled. Your words are back in the box.",
    "w.tookback.one": "Taken back. Your words are back in the box.",
    "w.back.fail": "Could not take it back: the call server did not answer.",
    "w.sent.first": "Sent. The first one was answered already.",
    "w.sent.again": "Sent again.",
    "w.speak.fail": "Could not read the answer aloud.",
    "w.speak.fail.srv": "Could not read the answer aloud: the call server did not answer.",
    "w.announce.sent": "Your question was sent.",
    "s.keypoints": "Key points",
    "s.st.voice": "Preparing the voice",
    "s.more": "Show all",
    "q.sent": "Sent",
    "q.read": "Read by Claude",
    "who.name": "Who answers this session", "who.claude": "Claude",
    "who.missing": "No persona “{id}” is set up here, so Claude answers this session.",
    "src.name": "Sources", "kept": "Kept in {who}'s memory as {kind} {id}.", "kept.item": "item",
    "s.less": "Show less",
    "s.answer": "Answer {n}",
    "s.corrected": "Replaced by your correction",
    "s.notread": "Not read aloud: {why}",
    "s.speechfailed": "speech failed",
    "s.pp.pause": "Pause",
    "s.pp.play": "Play",
    "st.shows": "The stage shows {title}.",
    "st.found.first": "Found it: {name} (first try)", "st.found": "Found it: {name} (try {n})", "st.gaveup": "Gave up on: {q}",
    "st.frame": "Stage: {title}, {kind}, board {i} of {n}",
    "st.board": "board",
    "st.sayback": "Say it in your own words, then Send",
    "st.more": "Want more?",
    "st.hint": "Answer in the text field, or press Talk.",
    "st.another": "Another example, please.",
    "pl.blocked": "The browser blocked playback. Press Play.",
    "pl.unsupported": "Cannot play this audio file.",
    "pl.failed": "Playback failed. Press Play.",
    "pl.failed.why": "Playback failed: {why}. Press Play.",
    "pl.load.net": "Cannot load the audio file: the connection dropped.",
    "pl.load.bad": "Cannot load the audio file: it is damaged.",
    "pl.load.missing": "Cannot load the audio file: it is missing or not supported.",
    "pl.load": "Cannot load the audio file.",
  },
};
const uiLang = "en";        // the language of the page's words: always English
// Who answers this note when it is not Claude: a persona (the server's talk_personas.py), as {id, name}. On the page with no
// call it is the one chosen in the row above the field (pickedPersona, never stored: every new page starts on Claude), then the
// one the note was made with. Every word of the page that names the answerer says "Claude"; on a persona's note t() says the
// persona's name there instead, so no string is written twice.
let pickedPersona = "";
function personaOf() {
  if (CFG.personaOf) return CFG.personaOf;
  if (CFG.note && CFG.note.persona) return CFG.note.persona;
  if (typeof view === "object" && view && view.persona) return view.persona;
  if (pickedPersona && !CFG.token) return (CFG.personas || []).find(p => p.id === pickedPersona) || null;
  return null;
}
const WHO_KEEPS = /^(who\.|note\.noattach$)/;   // the words that mean Claude itself, whoever answers
function asAnswerer(s, who) { return s.replace(/(^|[^\p{L}\p{N}])Claude(?![\p{L}\p{N}])/gu, (_, pre) => pre + who); }
function t(key, vars) {
  let s = (I18N[uiLang] && I18N[uiLang][key]) ?? I18N.en[key] ?? key;
  const p = personaOf();
  if (p && p.name) {
    if (key === "ph.talk") return p.placeholder || t("ph.ask", {who: p.name});
    if (!WHO_KEEPS.test(key)) s = asAnswerer(s, p.name);
  }
  return vars ? s.replace(/\{(\w+)\}/g, (_, k) => (vars[k] ?? "")) : s;
}
// A count: the key's .one for 1, else .other; {n} is the count.
function tn(key, n, vars) { return t(key + (n === 1 ? ".one" : ".other"), {n, ...(vars || {})}); }
const tr = t, trn = tn;   // for the files whose functions keep a local named t (call-wait.js, call-shell.js, call-stage.js, call-player.js)
const T_ATTRS = {"data-t-aria": "aria-label", "data-t-tip": "data-tip", "data-t-title": "title", "data-t-ph": "placeholder"};
// Puts the words into every element that names a key; a language that has not changed leaves the page alone.
function translateStatic(root = document) {
  for (const el of root.querySelectorAll("[data-t]")) el.textContent = t(el.dataset.t);
  for (const [attr, to] of Object.entries(T_ATTRS)) {
    for (const el of root.querySelectorAll("[" + attr + "]")) el.setAttribute(to, t(el.getAttribute(attr)));
  }
}
// The words go into the markup once; the page's language never changes after that.
function applyLang() {
  if (document.documentElement.lang === uiLang) return;
  document.documentElement.lang = uiLang;
  translateStatic();
  if (typeof relabelPage === "function") relabelPage();
}
applyLang();

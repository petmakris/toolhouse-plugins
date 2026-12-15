// A world board's cues, worked out from the frames alone (pure: run under node by test_stage_world.py).
//
// A world board is one living scene the voice moves through (webcompanion's world page, references/boards.md, World
// section). Talk compiles each sentence into a frame; the new verbs ride in `frame.att.cues` as [{verb, args}] in the order
// said, `att.go` is a list of keys, and a frame with `focus` and no `att` is a go there, as on a depth board. Keys carry
// `node:` as on a depth board; the world page knows them bare (`stockroom`, `jobbook#step:6`, `workshop/stockroom-index`).
//
// The world keeps state (its form, what grew, the notes, the page open, the time), so the stage posts every frame's cues
// in order. A step back is a reset and the cues of frames 1 to n again with no animation, so a seek draws the same
// picture as playing straight through. Only the frame stepped into animates.

export const WORLD_VERBS = new Set(["go", "fly", "morph", "open", "click", "scroll", "note", "grow", "time", "compare"]);

export const worldKey = (k) => (typeof k === "string" ? k.replace(/^node:/, "") : k);

const KEYED = ["key", "id", "from", "center"];
function normArgs(args) {
  if (Array.isArray(args)) return { keys: args.map(worldKey) };
  if (typeof args === "string") return { key: worldKey(args) };
  const out = { ...(args || {}) };
  for (const k of KEYED) if (typeof out[k] === "string") out[k] = worldKey(out[k]);
  if (Array.isArray(out.keys)) out.keys = out.keys.map(worldKey);
  return out;
}
function goCue(keys) {
  const ks = keys.map(worldKey);
  return { verb: "go", args: { keys: ks, key: ks[0] } };
}

// The cues the voice says on one frame, in order.
export function cuesOf(frame) {
  if (!frame) return [];
  const att = frame.att;
  if (att && Array.isArray(att.cues) && att.cues.length) {
    return att.cues.filter((c) => c && WORLD_VERBS.has(c.verb)).map((c) => {
      const args = normArgs(c.args);
      if (c.verb === "go" && Array.isArray(args.keys) && !args.key) args.key = args.keys[0];
      return { verb: c.verb, args };
    });
  }
  if (att && Array.isArray(att.go) && att.go.length) return [goCue(att.go)];
  if (!att && Array.isArray(frame.focus) && frame.focus.length) return [goCue(frame.focus)];
  return [];
}

// A spot or trace with no camera cue of its own: the keys it lights, which the camera must reach if they are not in view.
const MOVES = new Set(["go", "fly", "open", "click", "scroll"]);
export function lightsOf(frame) {
  const att = frame && frame.att;
  if (!att || cuesOf(frame).some((c) => MOVES.has(c.verb))) return [];
  return (att.spot || att.trace || []).map(worldKey);
}

// The camera cue that brings lit keys into view: parts of one entity are scrolled to on its live page; anything else is a go.
export function reachCue(keys) {
  if (!keys.length) return null;
  const owners = new Set(keys.map((k) => k.split("#")[0]));
  if (keys.every((k) => k.includes("#")) && owners.size === 1) return { verb: "scroll", args: { key: keys[0] } };
  return goCue(keys);
}

// What to post to take the world from frame `at` (what it shows now; 0 is the start) to frame `n`. The rest frame and
// anything past it hold: the world stays where the last sentence left it. Returns {reset, cues: [{verb, args, animate,
// n, reach?}], at}; a cue with `reach` is posted only when its keys are not in view.
export function planWorld(scene, at, n, forward) {
  const frames = (scene && scene.frames) || [];
  const rest = scene && Number.isInteger(scene.rest) ? scene.rest : frames.length;
  const target = Math.max(0, Math.min(n, rest - 1, frames.length - 1));
  const from = Number.isInteger(at) && at >= 0 ? at : 0;
  if (target === from) return { reset: false, cues: [], at: from };
  const reset = target < from;
  const start = reset ? 1 : from + 1;
  const cues = [];
  for (let i = start; i <= target; i++) {
    const last = i === target, animate = !reset && !!forward && last;
    for (const c of cuesOf(frames[i])) cues.push({ ...c, animate, n: i });
    if (last) {
      const r = reachCue(lightsOf(frames[i]));
      if (r) cues.push({ ...r, animate, n: i, reach: true });
    }
  }
  return { reset, cues, at: target };
}

// One world is the stage of the whole call, and each answer that steps it has its own scene (`scenes`, keyed by answer).
// What the world shows at an answer's frame is every earlier answer played through, then this one up to the frame: a
// place the voice opened or grew two answers ago stays so (14 December 2026: the frame count of one answer's scene was
// read against the next one's). From `had` ({answer, at},
// what the world shows now; null for nothing) to answer `answer` at frame `n`. A later answer goes on from where the
// world is; an earlier one, or a world that shows nothing, starts again. Returns {reset, cues, at} like planWorld.
const answerOrder = (scenes) => Object.keys(scenes || {}).filter((a) => scenes[a]).sort((a, b) => Number(a) - Number(b));
export function planWorldCall(scenes, had, answer, n, forward) {
  const order = answerOrder(scenes), key = String(answer);
  const scene = scenes && scenes[key];
  if (!scene) return { reset: false, cues: [], at: had ? had.at : 0 };
  if (had && had.answer === key) return planWorld(scene, had.at, n, forward);
  const until = (a) => Number(a) < Number(key);
  const later = had && had.answer != null && Number(had.answer) < Number(key) && scenes[had.answer];
  const reset = !later && !!had && (had.at > 0 || had.answer != null);
  const cues = [];
  const whole = (sc, from) => planWorld(sc, from, Infinity, false).cues.filter((c) => !c.reach).map((c) => ({ ...c, animate: false }));
  if (later) cues.push(...whole(scenes[had.answer], had.at));
  for (const a of order) if (until(a) && (!later || Number(a) > Number(had.answer))) cues.push(...whole(scenes[a], 0));
  const own = planWorld(scene, 0, n, forward);
  return { reset, cues: cues.concat(own.cues), at: own.at };
}

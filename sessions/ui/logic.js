"use strict";
// Decisions of the Logins and Skills views that hold no DOM, so node can run them (tests/test_sessions_logic.py).
// A profile entry of a save answer holds every hide and show of that profile; any other entry is one change.
const Logic = {
  savedCount(done) {
    let n = 0;
    for (const x of done || []) n += x && (x.hide || x.show) ? (x.hide || []).length + (x.show || []).length : 1;
    return n;
  },
  // A save sent `sent` ([key, change] pairs). A change staged while it ran, or staged again under the same key, stays.
  dropSent(staged, sent) {
    for (const [k, c] of sent) if (staged.get(k) === c) staged.delete(k);
  },
  // Edit file / Edit description opens on the staged text when there is one; `moved` says the disk differs from its base.
  editStart(staged, disk) {
    if (!staged) return { text: disk.text, base: disk.base, moved: false };
    return { text: staged.text, base: staged.base === undefined ? disk.base : staged.base, moved: staged.base !== undefined && staged.base !== disk.base };
  },
};
if (typeof module !== "undefined") module.exports = Logic;

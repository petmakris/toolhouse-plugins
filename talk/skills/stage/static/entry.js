// Loaded by the daemon's shell page after /_wc/core.js.
const add = (attrs) => { const l = document.createElement("link"); Object.assign(l, attrs); document.head.append(l); };
// Inter ships beside these files (stage.css), visuals.css draws the shared sequence and flowchart tools, and
// vz.css the architecture map (map_svg), spotlight.css an annotated screenshot (a screen board), buildup.css a build-up
// drawn as cards and buildup-editor.css one drawn in its editor. vendor/backdrop-code.css, the code theme of
// @petmakris/backdrop, comes first: every code board and build-up reads its colours.
add({ rel: "stylesheet", href: new URL("vendor/backdrop-code.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("visuals.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("vz.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("spotlight.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("buildup.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("buildup-editor.css", import.meta.url).href });
add({ rel: "stylesheet", href: new URL("stage.css", import.meta.url).href });
await import("./stage.js");

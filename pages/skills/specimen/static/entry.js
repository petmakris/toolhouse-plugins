/* entry.js — specimen's registered asset entry point. The four scripts download in parallel and run in this order
   (wc-boot.js, the package's): specimen.js draws the answers of the threads with markdown-it and WcThreads. */
import { loader } from "./wc-boot.js";

const { fail, loadStylesheet, loadScripts } = loader(import.meta.url);

loadStylesheet("specimen.css");
Promise.all(loadScripts(["markdown-it.min.js", "wc-threads.js", "wc-open.js", "specimen.js"]))
  .catch((e) => fail("This page failed to load: " + e.message));

// Pictures sent with a message: a screenshot, a photo, a file from the desktop.
//
//   the Tools row "Attach image" opens the file picker (a phone offers its camera and gallery); a file dragged onto the page shows a
//   drop zone and attaches on release; a picture pasted from the clipboard attaches too. Each shows as a thumbnail above the field with
//   a button that removes it. Nothing is uploaded until Send: the page keeps the files, `uploadImages()` sends them to the call
//   (POST /api/attach) and Send names them in /api/say as `images`. The server keeps each as a file of the note and tells Claude its path.
//
//   hasImages()      a picture waits to be sent
//   uploadImages()   the stored names, in order; null when one could not be sent (the page says why and keeps them)
//   clearImages()    the pictures went with the message

const IMG_TYPES = ["image/png", "image/jpeg", "image/gif", "image/webp"], IMG_MAX = 6, IMG_BYTES = 15 * 1024 * 1024;
let images = [];   // {file, url (a local preview), name (the stored name once uploaded)}
const hasImages = () => images.length > 0;
const imagesOffered = () => !CFG.readonly && !view.ended;

function addImages(files) {
  if (!imagesOffered()) return;
  const list = [...files];
  const pics = list.filter(f => IMG_TYPES.includes(f.type) && f.size > 0 && f.size <= IMG_BYTES);
  if (list.length && pics.length < list.length) noteSend(t("img.notimage"), "warn", true);
  for (const file of pics) {
    if (images.length >= IMG_MAX) { noteSend(t("img.toomany", {n: IMG_MAX}), "warn", true); break; }
    images.push({file, url: URL.createObjectURL(file), name: null});
  }
  if (!pics.length) return;
  paintImages();
  setDrawer("half"); $("text").focus();   // the toolbar with Send is in the open drawer
}
function removeImage(img) {
  images = images.filter(x => x !== img); URL.revokeObjectURL(img.url);
  paintImages();
}
function clearImages() {
  for (const img of images) URL.revokeObjectURL(img.url);
  images = []; paintImages();
}
function paintImages() {
  const strip = $("imgstrip");
  strip.replaceChildren(...images.map(img => {
    const item = document.createElement("div"); item.className = "imgthumb"; item.setAttribute("role", "listitem");
    const pic = document.createElement("img"); pic.src = img.url; pic.alt = t("img.alt"); pic.draggable = false;
    const x = document.createElement("button"); x.type = "button"; x.className = "imgx"; x.setAttribute("aria-label", t("img.remove")); x.title = t("img.remove");
    x.innerHTML = '<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>';
    x.onclick = () => removeImage(img);
    item.append(pic, x); return item;
  }));
  strip.hidden = !images.length;
  $("sendtext").disabled = !$("text").value.trim() && !hasImages();
  paintMic();
}
async function uploadImages() {
  try {
    for (const img of images) {
      if (img.name) continue;
      const resp = await api("/api/attach?" + new URLSearchParams({name: img.file.name || "image"}), {method: "POST", body: img.file, headers: {"Content-Type": img.file.type}});
      const body = await resp.json().catch(() => ({}));
      if (!resp.ok) throw new Error(body.error || "HTTP " + resp.status);
      img.name = body.name;
    }
    return images.map(img => img.name);
  } catch (err) { showError(t("img.fail", {why: err.message})); noteSend(t("w.notsent"), "warn"); return null; }
}

// ---- the ways in --------------------------------------------------------------------------------------------------------
$("imgrow").onclick = () => $("imgfile").click();
$("imgfile").onchange = () => { addImages($("imgfile").files); $("imgfile").value = ""; };
// A picture pasted from the clipboard (a screenshot copied to it) attaches; pasted words go to the field as always.
document.addEventListener("paste", ev => {
  const files = [...(ev.clipboardData ? ev.clipboardData.files : [])].filter(f => f.type.startsWith("image/"));
  if (!files.length || !imagesOffered()) return;
  ev.preventDefault(); addImages(files);
});

// A file dragged over the page shows the drop zone and attaches on release. Only files count: dragged words or a link are left alone.
let dragDepth = 0;
const dragsFiles = ev => !!ev.dataTransfer && [...(ev.dataTransfer.types || [])].includes("Files");
const dropShow = on => { $("dropzone").hidden = !on; };
window.addEventListener("dragenter", ev => { if (!dragsFiles(ev) || !imagesOffered()) return; ev.preventDefault(); dragDepth++; dropShow(true); });
window.addEventListener("dragover", ev => { if (!dragsFiles(ev) || !imagesOffered()) return; ev.preventDefault(); ev.dataTransfer.dropEffect = "copy"; });
window.addEventListener("dragleave", ev => { if (!dragsFiles(ev)) return; dragDepth = Math.max(0, dragDepth - 1); if (!dragDepth) dropShow(false); });
window.addEventListener("drop", ev => {
  if (!dragsFiles(ev)) return;
  ev.preventDefault(); dragDepth = 0; dropShow(false);
  if (imagesOffered()) addImages(ev.dataTransfer.files);
});

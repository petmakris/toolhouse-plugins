// The changed files as an IDE's commit window shows them: modules, then folders, then files. No DOM here.

// "shop/src/main/java/com/acme/A.java" is in module "shop.main", at "java/com/acme". Any other file is in the root module.
const MODULE = /^(?:(.+)\/)?src\/([^/]+)\/(?=(?:java|kotlin|groovy|scala|resources)\/)/;

// Test code: a source set such as src/test or src/integrationTest, else the names other languages use. A package called
// "test" inside src/main is production code.
const TEST_SET = /(?:^|\/)src\/(?:\w*T|(?:[\w-]*-)?t)est(?:s|[A-Z]\w*)?\//;
const TEST_NAME = /(?:^|\/)(?:tests?|__tests__|e2e)\/|[._-](?:test|spec)\.\w+$|(?:^|\/)(?:test_[^/]*|conftest)\.py$/;
export const isTest = (path) => TEST_SET.test(path) || (!/(?:^|\/)src\/main\//.test(path) && TEST_NAME.test(path));

const byName = (a, b) => a.name.localeCompare(b.name, "en", { sensitivity: "base", numeric: true });

// [{key, name, module, dirs, files, count}]; a folder that holds only one folder is joined with it.
export function tree(files, root) {
  const modules = new Map();
  const node = (key, name) => ({ key, name, dirs: new Map(), files: [], count: 0 });
  for (const f of files) {
    const m = MODULE.exec(f.path);
    const id = m ? m[0] : "";
    if (!modules.has(id)) modules.set(id, Object.assign(node(id || "/", m ? [...(m[1] || root).split("/"), m[2]].join(".") : root), { module: true, first: !m }));
    let at = modules.get(id);
    at.count++;
    const steps = f.path.slice(id.length).split("/");
    const name = steps.pop();
    for (const s of steps) {
      if (!at.dirs.has(s)) at.dirs.set(s, node(at.key + s + "/", s));
      at = at.dirs.get(s);
      at.count++;
    }
    at.files.push({ name, file: f });
  }
  const settle = (n) => {
    while (!n.module && n.dirs.size === 1 && !n.files.length) {
      const [only] = n.dirs.values();
      n = { ...only, name: n.name + "/" + only.name };
    }
    return { ...n, dirs: [...n.dirs.values()].map(settle).sort(byName), files: n.files.sort(byName) };
  };
  return [...modules.values()].map(settle).sort((a, b) => (b.first ? 1 : 0) - (a.first ? 1 : 0) || byName(a, b));
}

// Every file under these nodes, in the order the tree shows them.
export function inOrder(nodes) {
  return nodes.flatMap((n) => [...inOrder(n.dirs), ...n.files.map((f) => f.file)]);
}

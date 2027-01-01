// One file API for both places the app runs:
//  - on the phone: a folder private to Underdesk, through Capacitor Filesystem
//  - in a desktop browser (for testing): the same folder kept in IndexedDB
import { Capacitor } from "@capacitor/core";
import { Directory, Encoding, Filesystem } from "@capacitor/filesystem";
import { createStore, del, entries, get, set } from "idb-keyval";

export type Entry = { name: string; path: string; isDir: boolean; size: number; mtime: number };

export type Files = {
  list(path: string): Promise<Entry[]>;
  exists(path: string): Promise<Entry | null>;
  readText(path: string): Promise<string>;
  writeText(path: string, text: string): Promise<void>;
  writeBase64(path: string, base64: string): Promise<void>;
  mkdir(path: string): Promise<void>;
  remove(path: string, recursive: boolean): Promise<void>;
  rename(from: string, to: string): Promise<void>;
  copy(from: string, to: string): Promise<void>;
  /** Total bytes in a folder, including everything inside it. */
  size(path: string): Promise<number>;
  search(root: string, name: string): Promise<Entry[]>;
};

export const native = Capacitor.isNativePlatform();

/** Turns "docs/../notes" into "/notes" and refuses to leave the app folder. */
export function normalize(cwd: string, input: string): string {
  const raw = input.startsWith("/") ? input : `${cwd}/${input}`;
  const parts: string[] = [];
  for (const part of raw.split("/")) {
    if (!part || part === ".") continue;
    if (part === "..") parts.pop();
    else parts.push(part);
  }
  return "/" + parts.join("/");
}

export const baseName = (path: string) => path.split("/").filter(Boolean).pop() ?? "/";
export const parentOf = (path: string) => {
  const parts = path.split("/").filter(Boolean);
  parts.pop();
  return "/" + parts.join("/");
};

// --- Native ----------------------------------------------------------------

const nativeFiles: Files = {
  async list(path) {
    const { files } = await Filesystem.readdir({ path: path === "/" ? "" : path.slice(1), directory: Directory.Data });
    return files
      .map((f) => ({
        name: f.name,
        path: joinPath(path, f.name),
        isDir: f.type === "directory",
        size: f.size,
        mtime: f.mtime,
      }))
      .sort((a, b) => Number(b.isDir) - Number(a.isDir) || a.name.localeCompare(b.name));
  },
  async exists(path) {
    try {
      const s = await Filesystem.stat({ path: path.slice(1), directory: Directory.Data });
      return { name: baseName(path), path, isDir: s.type === "directory", size: s.size, mtime: s.mtime };
    } catch {
      return null;
    }
  },
  async readText(path) {
    const { data } = await Filesystem.readFile({ path: path.slice(1), directory: Directory.Data, encoding: Encoding.UTF8 });
    return String(data);
  },
  async writeText(path, text) {
    await Filesystem.writeFile({ path: path.slice(1), data: text, directory: Directory.Data, encoding: Encoding.UTF8, recursive: true });
  },
  async writeBase64(path, base64) {
    await Filesystem.writeFile({ path: path.slice(1), data: base64, directory: Directory.Data, recursive: true });
  },
  async mkdir(path) {
    await Filesystem.mkdir({ path: path.slice(1), directory: Directory.Data, recursive: true });
  },
  async remove(path, recursive) {
    const s = await nativeFiles.exists(path);
    if (!s) throw new Error(`${path} doesn't exist.`);
    if (s.isDir) await Filesystem.rmdir({ path: path.slice(1), directory: Directory.Data, recursive });
    else await Filesystem.deleteFile({ path: path.slice(1), directory: Directory.Data });
  },
  async rename(from, to) {
    await Filesystem.rename({ from: from.slice(1), to: to.slice(1), directory: Directory.Data, toDirectory: Directory.Data });
  },
  async copy(from, to) {
    await Filesystem.copy({ from: from.slice(1), to: to.slice(1), directory: Directory.Data, toDirectory: Directory.Data });
  },
  async size(path) {
    const s = await nativeFiles.exists(path);
    if (!s) return 0;
    if (!s.isDir) return s.size;
    let total = 0;
    for (const e of await nativeFiles.list(path)) total += await nativeFiles.size(e.path);
    return total;
  },
  async search(root, name) {
    const found: Entry[] = [];
    const walk = async (dir: string) => {
      for (const e of await nativeFiles.list(dir)) {
        if (e.name.toLowerCase().includes(name.toLowerCase())) found.push(e);
        if (e.isDir && found.length < 200) await walk(e.path);
      }
    };
    await walk(root);
    return found;
  },
};

// --- Browser fallback ------------------------------------------------------

type Node = { path: string; isDir: boolean; mtime: number; text?: string; base64?: string; size: number };
const store = createStore("underdesk-files", "files");

async function ensureRoot() {
  if (!(await get<Node>("/", store))) await set("/", { path: "/", isDir: true, mtime: Date.now(), size: 0 }, store);
}

const browserFiles: Files = {
  async list(path) {
    await ensureRoot();
    const prefix = path === "/" ? "/" : `${path}/`;
    const out: Entry[] = [];
    for (const [key, value] of await entries<string, Node>(store)) {
      if (key === "/" || !key.startsWith(prefix)) continue;
      const rest = key.slice(prefix.length);
      if (!rest || rest.includes("/")) continue;
      out.push(toEntry(value));
    }
    return out.sort((a, b) => Number(b.isDir) - Number(a.isDir) || a.name.localeCompare(b.name));
  },
  async exists(path) {
    await ensureRoot();
    const node = await get<Node>(path, store);
    return node ? toEntry(node) : null;
  },
  async readText(path) {
    const node = await get<Node>(path, store);
    if (!node || node.isDir) throw new Error(`${path} isn't a file.`);
    if (node.text !== undefined) return node.text;
    return new TextDecoder().decode(base64ToBytes(node.base64 ?? ""));
  },
  async writeText(path, text) {
    await ensureParents(path);
    await set(path, { path, isDir: false, mtime: Date.now(), text, size: new TextEncoder().encode(text).length }, store);
  },
  async writeBase64(path, base64) {
    await ensureParents(path);
    await set(path, { path, isDir: false, mtime: Date.now(), base64, size: Math.floor((base64.length * 3) / 4) }, store);
  },
  async mkdir(path) {
    await ensureParents(path);
    if (!(await get<Node>(path, store))) await set(path, { path, isDir: true, mtime: Date.now(), size: 0 }, store);
  },
  async remove(path, recursive) {
    const node = await get<Node>(path, store);
    if (!node) throw new Error(`${path} doesn't exist.`);
    const children = (await entries<string, Node>(store)).filter(([k]) => k.startsWith(`${path}/`));
    if (node.isDir && children.length && !recursive) throw new Error(`${path} isn't empty. Use rm -r to remove it with everything in it.`);
    for (const [k] of children) await del(k, store);
    await del(path, store);
  },
  async rename(from, to) {
    await moveTree(from, to, true);
  },
  async copy(from, to) {
    await moveTree(from, to, false);
  },
  async size(path) {
    const node = await get<Node>(path, store);
    if (!node) return 0;
    if (!node.isDir) return node.size;
    let total = 0;
    const prefix = path === "/" ? "/" : `${path}/`;
    for (const [k, v] of await entries<string, Node>(store)) if (k.startsWith(prefix) && !v.isDir) total += v.size;
    return total;
  },
  async search(root, name) {
    const found: Entry[] = [];
    for (const [k, v] of await entries<string, Node>(store)) {
      if (k === "/" || !(k === root || k.startsWith(root === "/" ? "/" : `${root}/`))) continue;
      if (baseName(k).toLowerCase().includes(name.toLowerCase())) found.push(toEntry(v));
      if (found.length >= 200) break;
    }
    return found;
  },
};

async function ensureParents(path: string) {
  const parts = path.split("/").filter(Boolean);
  let current = "";
  for (const part of parts.slice(0, -1)) {
    current += `/${part}`;
    if (!(await get<Node>(current, store))) await set(current, { path: current, isDir: true, mtime: Date.now(), size: 0 }, store);
  }
}

async function moveTree(from: string, to: string, removeSource: boolean) {
  const node = await get<Node>(from, store);
  if (!node) throw new Error(`${from} doesn't exist.`);
  await ensureParents(to);
  const items = (await entries<string, Node>(store)).filter(([k]) => k === from || k.startsWith(`${from}/`));
  for (const [k, v] of items) {
    const target = to + k.slice(from.length);
    await set(target, { ...v, path: target, mtime: Date.now() }, store);
    if (removeSource) await del(k, store);
  }
}

function toEntry(node: Node): Entry {
  return { name: baseName(node.path), path: node.path, isDir: node.isDir, size: node.size, mtime: node.mtime };
}

function joinPath(dir: string, name: string) {
  return dir === "/" ? `/${name}` : `${dir}/${name}`;
}

function base64ToBytes(base64: string) {
  const bin = atob(base64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

export const files: Files = native ? nativeFiles : browserFiles;

export function fileSizeText(bytes: number) {
  if (bytes >= 1e9) return `${(bytes / 1e9).toFixed(1)} GB`;
  if (bytes >= 1e6) return `${Math.round(bytes / 1e6)} MB`;
  if (bytes >= 1e3) return `${Math.round(bytes / 1e3)} KB`;
  return `${bytes} B`;
}

/** Reads a picked file as base64 without loading it all as text. */
export function readAsBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result).split(",")[1] ?? "");
    reader.onerror = () => reject(new Error("The file couldn't be read."));
    reader.readAsDataURL(file);
  });
}

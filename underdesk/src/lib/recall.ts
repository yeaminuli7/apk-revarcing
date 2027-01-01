import { and, asc, eq, isNull, sql } from "drizzle-orm";
import { db } from "@/db";
import { memories, passages, type RecalledItem } from "@/db/schema";
import { embed } from "./engine";

/**
 * Remembers what was said and finds it again when it bears on a new message.
 *
 * Text is cut into passages as it's saved. A small embedding model turns each
 * into a vector so "my puppy" finds "my dog Biscuit". Without that model the
 * same passages are searched by word instead.
 */

const PASSAGE_LENGTH = 500;
/** People mix facts with requests. Kept apart, only the fact comes back. */
const SENTENCE = 30;
/** Below this, granite-embedding calls two texts unrelated. Measured, not guessed. */
const RELATED = 0.62;
/** Only keep what is nearly as close as the best match. */
const MARGIN = 0.08;

// --- Saving ---------------------------------------------------------------

/** Joins sentences until a passage reaches `enough` characters. */
function split(text: string, enough = PASSAGE_LENGTH): string[] {
  const out: string[] = [];
  let current = "";
  for (const piece of text.split(/\n{2,}|(?<=[.!?。！？])\s+/)) {
    const clean = piece.replace(/\s+/g, " ").trim();
    if (!clean) continue;
    if (current && (current.length >= enough || current.length + clean.length + 1 > PASSAGE_LENGTH)) {
      out.push(current);
      current = "";
    }
    current = current ? `${current} ${clean}` : clean;
    while (current.length > PASSAGE_LENGTH) {
      out.push(current.slice(0, PASSAGE_LENGTH));
      current = current.slice(PASSAGE_LENGTH);
    }
  }
  if (current) out.push(current);
  return out.slice(0, 120);
}

const REQUEST =
  /^(please|write|give|suggest|explain|tell|summari[sz]e|fix|translate|make|create|list|show|help|describe|convert|rewrite|compare|find|answer|say|continue|add|remove|change|generate|draft|plan|recommend|name|let's|can you|could you|would you)\b/i;

/** Questions and requests hold no facts, and match new requests by accident. */
function statementsIn(text: string) {
  return text
    .split(/(?<=[.!?。！？])\s+|\n+/)
    .map((s) => s.trim())
    .filter((s) => !/[?？]["')\s]*$/.test(s) && !REQUEST.test(s))
    .filter((s) => s.split(/\s+/).length >= 3 || s.length >= 14)
    .join("\n\n");
}

export async function rememberMessage(input: {
  userId: string;
  messageId: number;
  role: "user" | "assistant";
  content: string;
}) {
  const { userId, messageId, role, content } = input;
  // A one-line reply is mostly a small model's guess. Recalling it later would
  // turn a wrong answer into a remembered fact.
  if (role === "assistant" && content.length < 200) return;
  const texts = role === "user" ? split(statementsIn(content), SENTENCE) : split(content);
  if (!texts.length) return;
  await db
    .insert(passages)
    .values(texts.map((text) => ({ userId, messageId, role, text })));
}

/** Call after a memory is created or edited. */
export async function rememberMemory(userId: string, memoryId: string, content: string) {
  await db.transaction(async (tx) => {
    await tx.delete(passages).where(eq(passages.memoryId, memoryId));
    await tx
      .insert(passages)
      .values(split(content).map((text) => ({ userId, memoryId, text })));
  });
  void indexPending(userId).catch(console.error);
}

/** Numbers from -127 to 127 are plenty for comparing, at a quarter of the size. */
function pack(vector: readonly number[]) {
  const scale = 127 / Math.max(1e-9, ...vector.map(Math.abs));
  return Buffer.from(Int8Array.from(vector, (v) => Math.round(v * scale)).buffer);
}

/** Gives vectors to passages that don't have one yet. */
export async function indexPending(userId: string, limit = 400) {
  const rows = await db
    .select({ id: passages.id, text: passages.text })
    .from(passages)
    .where(and(eq(passages.userId, userId), isNull(passages.vector)))
    .orderBy(asc(passages.id))
    .limit(limit);
  for (const row of rows) {
    const vector = await embed(row.text);
    if (!vector) return;
    await db
      .update(passages)
      .set({ vector: pack(vector) })
      .where(eq(passages.id, row.id));
  }
}

/** "Remember that I'm allergic to nuts" is saved without asking the model. */
export async function saveIfAsked(userId: string, text: string) {
  const match = text.match(
    /^\s*(?:please\s+)?remember(?:\s+that\b|\s*:|\s+(?=(?:my|i|i'm|i’m|we|our)\b))[\s,:]*(.{3,500})$/i,
  );
  const said = match?.[1].trim();
  if (!said) return null;
  const content = said[0].toUpperCase() + said.slice(1);
  const [existing] = await db
    .select()
    .from(memories)
    .where(and(eq(memories.userId, userId), eq(memories.content, content)))
    .limit(1);
  if (existing) return existing;
  const [row] = await db.insert(memories).values({ userId, content }).returning();
  await rememberMemory(userId, row.id, content);
  return row;
}

export async function pinnedMemories(userId: string): Promise<string[]> {
  const rows = await db
    .select({ content: memories.content })
    .from(memories)
    .where(and(eq(memories.userId, userId), eq(memories.pinned, true)))
    .orderBy(memories.createdAt);
  return rows.map((r) => r.content);
}

// --- Finding --------------------------------------------------------------

type Search = {
  userId: string;
  text: string;
  chatId: string;
  /** Messages from here on are already sent in full. */
  windowStart: number;
};

/** Everything of this person's that isn't already in front of the model. */
const searchable = (input: Search) => sql`
  from passages p
    left join messages m on m.id = p.message_id
    left join memories k on k.id = p.memory_id
  where p.user_id = ${input.userId}
    and not coalesce(k.pinned, false)
    and not coalesce(m.chat_id = ${input.chatId} and m.id >= ${input.windowStart}, false)`;

export async function recallFor(input: Search): Promise<RecalledItem[]> {
  await indexPending(input.userId, 64);
  const vector = await embed(input.text.slice(0, 2000));
  const ids = vector ? await byMeaning(input, pack(vector)) : await byWords(input);
  if (ids.length === 0) return [];

  const { rows } = await db.execute<{
    id: number;
    role: "user" | "assistant" | null;
    text: string;
    chat_id: string | null;
    title: string | null;
  }>(sql`
    select p.id, p.role, p.text, m.chat_id, c.title
    from passages p
      left join messages m on m.id = p.message_id
      left join chats c on c.id = m.chat_id
    where p.id in (${sql.join(ids.map((id) => sql`${id}`), sql`, `)})`);

  const items: RecalledItem[] = [];
  const seen = new Set<string>();
  for (const id of ids) {
    const row = rows.find((r) => r.id === id);
    if (!row || seen.has(row.text.toLowerCase())) continue;
    seen.add(row.text.toLowerCase());
    items.push(
      row.chat_id
        ? {
            source: "chat",
            role: row.role ?? "user",
            text: row.text,
            chatId: row.chat_id,
            chatTitle: row.title ?? "Chat",
          }
        : { source: "memory", text: row.text },
    );
    if (items.length === 4) break;
  }
  return items;
}

async function byMeaning(input: Search, query: Buffer): Promise<number[]> {
  const { rows } = await db.execute<{ id: number; role: string | null; vector: Buffer }>(
    sql`select p.id, p.role, p.vector ${searchable(input)} and p.vector is not null`,
  );
  const wanted = new Int8Array(query.buffer, query.byteOffset, query.length);
  const wantedLength = Math.sqrt(wanted.reduce((sum, v) => sum + v * v, 0));

  const scored = rows
    .map((row) => {
      const v = new Int8Array(row.vector.buffer, row.vector.byteOffset, row.vector.length);
      let dot = 0;
      let length = 0;
      for (let i = 0; i < v.length; i++) {
        dot += v[i] * wanted[i];
        length += v[i] * v[i];
      }
      const closeness = dot / (Math.sqrt(length) * wantedLength || 1);
      // Between equals, what the person said comes before what a model replied.
      return { id: row.id, score: row.role === "assistant" ? closeness - 0.03 : closeness };
    })
    .sort((a, b) => b.score - a.score || b.id - a.id);
  const best = scored[0]?.score ?? 0;
  return scored
    .filter((s) => s.score >= RELATED && s.score >= best - MARGIN)
    .slice(0, 8)
    .map((s) => s.id);
}

/** Words too common in requests to say anything about the subject. */
const FILLER = new Set(
  "tell give write explain pleas help want need know like make think say ask show find get let use thing could would also good best way someth anyth remind rememb earlier said told talk mention chat messag question answer short sentenc one two three hello hey thank ok yes no".split(
    " ",
  ),
);

async function byWords(input: Search): Promise<number[]> {
  const { rows } = await db.execute<{ words: string[] }>(
    sql`select tsvector_to_array(to_tsvector('english', ${input.text.slice(0, 4000)})) as words`,
  );
  const words = rows[0].words
    .filter((w) => !FILLER.has(w) && /^[\p{L}\p{N}_.@-]+$/u.test(w))
    .slice(0, 40);
  if (words.length === 0) return [];
  const query = words.map((w) => `'${w}'`).join(" | ");
  const list = sql`array[${sql.join(words.map((w) => sql`${w}`), sql`, `)}]::text[]`;
  const found = await db.execute<{ id: number; hits: number }>(sql`
    select p.id,
      (select count(*)::int from unnest(${list}) w
        where w = any(tsvector_to_array(to_tsvector('english', p.text)))) as hits
    ${searchable(input)}
      and to_tsvector('english', p.text) @@ ${query}::tsquery
    order by hits desc, p.role nulls first, p.id desc
    limit 8`);
  return found.rows.filter((r) => r.hits / words.length >= 0.25).map((r) => r.id);
}

/**
 * Turned into text the same way every time. A chat replayed later produces the
 * identical prompt, so the engine can reuse the part it has already read.
 */
export function withBackground(content: string, recalled: RecalledItem[] | null) {
  if (!recalled?.length) return content;
  const list = (heading: string, items: RecalledItem[]) =>
    items.length ? `${heading}\n${items.map((i) => `- ${i.text}`).join("\n")}\n\n` : "";
  // Plain wording on purpose. Of several tried, small models used this best.
  return (
    list("Earlier, the user told you:", recalled.filter((i) => i.role !== "assistant")) +
    list("Earlier, you wrote:", recalled.filter((i) => i.role === "assistant")) +
    content
  );
}

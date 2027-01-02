// Turns timed words from the speech model into subtitle cues (SRT) or plain text.
// Pure functions, no browser APIs, so they can be checked without a phone.

export type TimedWord = { text: string; start: number; end: number };
export type Cue = { start: number; end: number; text: string };

const MAX_CUE_SECONDS = 6;
const MAX_CUE_WORDS = 12;
const PAUSE_SECONDS = 0.8;
const SENTENCE_END = /[.!?。！？]["')\]]?$/;

/** Groups words into cues: breaks at a pause, at a sentence end, or when a cue gets long. */
export function toCues(words: TimedWord[]): Cue[] {
  const cues: Cue[] = [];
  let current: TimedWord[] = [];

  const flush = () => {
    if (current.length === 0) return;
    cues.push({
      start: current[0].start,
      end: Math.max(current[current.length - 1].end, current[0].start + 0.3),
      text: current.map((w) => w.text).join(" ").replace(/\s+/g, " ").trim(),
    });
    current = [];
  };

  for (const word of words) {
    const text = word.text.trim();
    if (!text) continue;
    const last = current[current.length - 1];
    if (last && word.start - last.end > PAUSE_SECONDS) flush();
    current.push({ text, start: word.start, end: word.end });
    const span = word.end - current[0].start;
    if (current.length >= MAX_CUE_WORDS || span >= MAX_CUE_SECONDS || SENTENCE_END.test(text)) flush();
  }
  flush();
  return cues;
}

/** 00:01:02,345 — the SRT time format. */
export function srtTime(seconds: number): string {
  const ms = Math.max(0, Math.round(seconds * 1000));
  const h = Math.floor(ms / 3600000);
  const m = Math.floor((ms % 3600000) / 60000);
  const s = Math.floor((ms % 60000) / 1000);
  const r = ms % 1000;
  const pad = (n: number, width = 2) => String(n).padStart(width, "0");
  return `${pad(h)}:${pad(m)}:${pad(s)},${pad(r, 3)}`;
}

export function toSrt(words: TimedWord[]): string {
  return toCues(words)
    .map((cue, i) => `${i + 1}\n${srtTime(cue.start)} --> ${srtTime(cue.end)}\n${cue.text}\n`)
    .join("\n");
}

/** Plain text with a line break after each sentence, no times. */
export function toPlainText(words: TimedWord[]): string {
  return toCues(words)
    .map((cue) => cue.text)
    .join("\n")
    .trim();
}

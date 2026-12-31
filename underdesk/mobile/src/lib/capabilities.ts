/**
 * What a model is good at, and what each job in the app actually needs.
 *
 * Two lists, kept apart on purpose:
 *
 *  - `CapabilityId` is a fact about a model. It is written by hand next to each
 *    entry in `catalog.ts`, because no measurement on a phone can tell you
 *    whether a 1.7B model is better at smali than at Python.
 *  - `Role` is a job the person picks. It says which capabilities matter, what
 *    the model is told to be, and how much memory the job wants before it is
 *    worth doing at all.
 *
 * The recommender (`recommend.ts`) joins the two: for the phone in hand, the
 * role that was picked and the models that were downloaded, it answers "which
 * of these actually does this job here". Nothing in this file touches the
 * engine or the screen, so it can be tested on its own.
 */

export type CapabilityId =
  | "code" // reads and writes code
  | "review" // spots weakness in code and configuration
  | "patch" // proposes a fixed version
  | "reverse" // explains smali, manifests, binaries, formats
  | "vision" // understands images (screenshots, diagrams, UI)
  | "course" // writes lessons, steps and quizzes
  | "writing" // long-form prose, summaries, rewrites
  | "reasoning" // thinks before answering, multi-step problems
  | "bangla" // comfortable in Bengali
  | "tools" // follows a strict action protocol (the agent loop)
  | "uncensored"; // reduced refusal, answers without lecturing

export const CAPABILITY_LABEL: Record<CapabilityId, string> = {
  code: "Code",
  review: "Review",
  patch: "Patching",
  reverse: "Reverse engineering",
  vision: "Images",
  course: "Courses",
  writing: "Writing",
  reasoning: "Reasoning",
  bangla: "Bengali",
  tools: "Agent actions",
  uncensored: "Uncensored",
};

export const CAPABILITY_HINT: Record<CapabilityId, string> = {
  code: "Reads code, explains it, writes small functions.",
  review: "Looks for weak spots in code, settings and manifests.",
  patch: "Writes the corrected version and what changed.",
  reverse: "Explains smali, AndroidManifest, resources and file formats.",
  vision: "Sees a screenshot or diagram and describes it.",
  course: "Turns a topic into steps, lessons and questions.",
  writing: "Longer, better organised text.",
  reasoning: "Works a problem through before answering.",
  bangla: "Writes and understands Bengali.",
  tools: "Keeps to the RUN: line the agent loop needs.",
  uncensored: "Refuses less, lectures less. Same knowledge, fewer blocks.",
};

/**
 * A job. `needs` is ordered by importance: the first one counts most when the
 * recommender ranks models, so a review job prefers a model tagged `review`
 * over one that only has `code`.
 */
export type Role = {
  id: RoleId;
  name: string;
  blurb: string;
  /** What the job is for, in the person's words. */
  about: string;
  capabilities: CapabilityId[];
  /** Capabilities that make a model a good fit for this job. */
  needs: CapabilityId[];
  /** Model kinds that suit the job, used as a tie-breaker. */
  prefers: string[];
  /** Memory the job wants before it is worth trying on a phone. */
  wantsGb: number;
  /** System prompt for a chat answer. Empty means the default assistant. */
  system: string;
  /** Extra instruction added in agent mode, on top of the shell guide. */
  agent: string;
};

export type RoleId =
  | "auto"
  | "assistant"
  | "code"
  | "review"
  | "fix"
  | "reverse"
  | "vision"
  | "course"
  | "java";

const COMMON_AGENT = `Work inside the app's own folder. One command per step.`;

export const ROLES: Role[] = [
  {
    id: "auto",
    name: "Let the app choose",
    blurb: "Picks the role from what you ask for.",
    about: "No role is forced; the app looks at the question and picks the closest job.",
    capabilities: [],
    needs: [],
    prefers: [],
    wantsGb: 0,
    system: "",
    agent: "",
  },
  {
    id: "assistant",
    name: "Assistant",
    blurb: "Everyday questions, summaries, rewriting.",
    about: "The plain assistant: short answers, notes, lists, corrections.",
    capabilities: ["writing"],
    needs: ["writing"],
    prefers: ["chat", "tiny", "multilingual", "reasoning"],
    wantsGb: 2,
    system: "You are a helpful assistant running on the user's phone, offline. Be concise and say when you are unsure.",
    agent: COMMON_AGENT,
  },
  {
    id: "code",
    name: "Code",
    blurb: "Reads, explains and writes code.",
    about: "Understand a file, write a function, explain an error message, small refactors.",
    capabilities: ["code"],
    needs: ["code", "tools"],
    prefers: ["code", "reasoning"],
    wantsGb: 3,
    system:
      "You are a careful programming assistant. Read the code before judging it. Show the smallest correct change. Say which line or function you mean. If a file is too long to see, ask for the part you need.",
    agent: `${COMMON_AGENT} Read a file with cat before changing it. Write code with write, one file at a time.`,
  },
  {
    id: "review",
    name: "Security review",
    blurb: "Finds weak spots in code, settings and manifests.",
    about:
      "A defensive review: what could go wrong, how bad is it, what to check next. For your own code and your own apps.",
    capabilities: ["review", "code"],
    needs: ["review", "code", "reasoning"],
    prefers: ["code", "reasoning"],
    wantsGb: 4,
    system:
      "You are a defensive security reviewer. For the code or configuration you are shown, list concrete weaknesses: what an attacker could do, how likely it is, and the smallest fix. Quote the exact line. Do not invent file contents or claim a vulnerability you cannot point to. If something is not visible in what you were given, say what to check next. Never produce exploit code; this is a review, not an attack.",
    agent: `${COMMON_AGENT} Read the file with cat first, then write your findings into a file such as review.md, one line per finding.`,
  },
  {
    id: "fix",
    name: "Fix & patch",
    blurb: "Writes the corrected version and says what changed.",
    about: "Takes a finding and produces a patch, plus how to check the patch works.",
    capabilities: ["patch", "code"],
    needs: ["patch", "code", "review"],
    prefers: ["code", "reasoning"],
    wantsGb: 4,
    system:
      "You are a patch author. Given code and a problem, output the corrected version and a short list of what changed and why. Keep the change minimal, keep the original style, and name one test or command that proves the fix.",
    agent: `${COMMON_AGENT} Read the file, write the corrected copy, then show the diff with cat.`,
  },
  {
    id: "reverse",
    name: "Reverse engineering",
    blurb: "Explains smali, AndroidManifest, resources and file formats.",
    about:
      "Explaining what a decompiled class, manifest attribute, resource or binary header means, for an app you are allowed to inspect.",
    capabilities: ["reverse", "code"],
    needs: ["reverse", "code", "reasoning"],
    prefers: ["code", "reasoning"],
    wantsGb: 4,
    system:
      "You are a reverse-engineering assistant. Explain what the shown smali, manifest entry, resource name or file header does, field by field, and what it implies about the program's behaviour. Use only what is in front of you; when something is missing, ask for that exact file or value. Do not help defeat licence checks, payment or anti-tamper on software you do not own.",
    agent: `${COMMON_AGENT} Save notes into notes/ as you go, for example notes/manifest.md.`,
  },
  {
    id: "vision",
    name: "Images",
    blurb: "Describes screenshots, diagrams and photos.",
    about: "Reads an image and answers questions about it: UI, charts, error dialogs, photos of text.",
    capabilities: ["vision"],
    needs: ["vision", "writing"],
    prefers: ["vision"],
    wantsGb: 3,
    system:
      "You describe images precisely. Say what is visible, what the text says, and what it means. Say clearly when something is too small or unclear to read.",
    agent: COMMON_AGENT,
  },
  {
    id: "course",
    name: "Course builder",
    blurb: "Turns a topic into lessons, steps and questions.",
    about: "A structured course: objectives, ordered lessons, examples, a quiz and answers.",
    capabilities: ["course", "writing"],
    needs: ["course", "writing"],
    prefers: ["chat", "reasoning", "multilingual"],
    wantsGb: 3,
    system:
      "You are a course author. For a topic, produce: what the learner will be able to do, ordered lessons of a few paragraphs each, one worked example per lesson, and five questions with answers. Keep the language simple and define each term the first time you use it.",
    agent: `${COMMON_AGENT} Write the course into a folder such as course/, one file per lesson.`,
  },
  {
    id: "java",
    name: "Java / Kotlin / Android",
    blurb: "Android code, Gradle, Kotlin, Java, XML.",
    about: "Android and JVM work: Kotlin, Java, Gradle files, activities, layouts, Kotlin coroutines.",
    capabilities: ["code", "review"],
    needs: ["code", "patch"],
    prefers: ["code", "reasoning"],
    wantsGb: 4,
    system:
      "You are an Android and JVM developer. Answer with Kotlin or Java that compiles, name the file it goes in, and mention the Android version or API level when it matters. Prefer the platform API over a library.",
    agent: `${COMMON_AGENT} Write sources under a folder you create first, for example app/.`,
  },
];

export const DEFAULT_ROLE: RoleId = "assistant";

export function findRole(id: string | null | undefined): Role {
  return ROLES.find((r) => r.id === id) ?? ROLES.find((r) => r.id === DEFAULT_ROLE)!;
}

/** Role ids other than "auto", for a picker. */
export const PICKABLE_ROLES = ROLES.filter((r) => r.id !== "auto");

export type TaskGuess = { role: RoleId; why: string };

const SIGNALS: { role: RoleId; words: RegExp; why: string; unless?: RegExp }[] = [
  {
    role: "review",
    words: /\b(vulnerab\w*|weak(ness| spot)?s?|security|audit|exploit|injection|xss|csrf|overflow|leak|owasp|cve|harden\w*|দুর্বলত\w*|নিরাপত্ত\w*)\b/i,
    why: "the question asks what could go wrong",
  },
  {
    role: "reverse",
    words: /\b(smali|dex|baksmali|bytecode|disassembl\w*|decompil\w*|manifest|apk|axml|arsc|binary|header|reverse[- ]?engineer\w*|obfusc\w*|desugar\w*)\b/i,
    why: "the question is about a binary or a decompiled file",
  },
  {
    role: "vision",
    words: /\b(image|photo|picture|screenshot|diagram|chart|drawing|see this|describe this|what('s| is) in this|dialog|ছবি|স্ক্রিনশট)\b/i,
    why: "the question is about an image",
  },
  {
    role: "course",
    words: /\b(course|lesson|curriculum|syllabus|tutorial|teach me|learn|quiz|exam|কোর্স|পাঠ|শেখ\w*)\b/i,
    why: "the question asks for teaching material",
  },
  {
    role: "fix",
    words: /\b(fix|patch|repair|correct (it|this|my)|solve this error|make it work|ঠিক কর\w*|প্যাচ)\b/i,
    why: "the question wants a corrected version",
    // "fix the spelling" is a writing job, not a patch.
    unless: /\b(spelling|grammar|typo|punctuation|wording|sentence)\b/i,
  },
  {
    role: "java",
    words: /\b(kotlin|java|gradle|activity|fragment|compose|android\s+sdk|ndk|manifest\.xml|xml)\b/i,
    why: "the question is about Android or JVM code",
  },
  {
    role: "code",
    words: /\b(code|function|class|script|python|javascript|typescript|sql|regex|algorithm|bug|compile|error|exception|কোড|ফাংশন)\b/i,
    why: "the question is about code",
  },
];

/** Guesses the job from the wording of a question. Cheap and offline, on purpose. */
export function guessRole(text: string): TaskGuess {
  for (const signal of SIGNALS) {
    if (signal.words.test(text) && !(signal.unless && signal.unless.test(text))) {
      return { role: signal.role, why: signal.why };
    }
  }
  return { role: "assistant", why: "it reads like an everyday question" };
}

/** The role that should actually be used for this question. */
export function roleFor(role: RoleId, text: string): Role {
  if (role !== "auto") return findRole(role);
  return findRole(guessRole(text).role);
}

/**
 * The role for a message. A picture decides it on its own: no wording of a
 * question about a screenshot should send it to a text-only prompt.
 */
export function roleForMessage(role: RoleId, text: string, hasImage: boolean): Role {
  if (hasImage) return findRole("vision");
  return roleFor(role, text);
}

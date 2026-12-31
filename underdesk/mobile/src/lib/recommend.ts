/**
 * Picks the right model for this phone and this job.
 *
 * Three questions, always in the same order, because each one can veto the next:
 *
 *  1. Does it fit? Memory on a phone is shared with Android, so a model that
 *     does not fit comfortably is worse than a smaller one that does: it either
 *     refuses to load or the app gets killed and the work is lost.
 *  2. Can it do the job? Capability tags are hand-written (see `catalog.ts`).
 *     A 0.5B model is not a security reviewer, and saying so up front saves the
 *     person from downloading 300 MB to find out.
 *  3. Which is best for this role among those that passed? Ties go to the
 *     model the role names as its preference, then to the one that fits most
 *     easily, then to the smaller download.
 *
 * Nothing here talks to the device or the engine: the profile and the list of
 * models are passed in, so the same logic runs in the Models screen, in the Chat
 * role bar and in the terminal.
 */
import { KIND_LABEL, MODELS, modelFit, type ModelFit, type ModelInfo } from "./catalog";
import { CAPABILITY_LABEL, type CapabilityId, type Role } from "./capabilities";
import type { Profile } from "./device";

export type Verdict = "best" | "good" | "weak" | "too-large";

export type Suggestion = {
  model: ModelInfo;
  fit: ModelFit;
  verdict: Verdict;
  /** Human sentence: why this one. */
  why: string;
  /** Capabilities of this role the model does not have. */
  missing: CapabilityId[];
  /** What this phone can give a model, in MB. */
  usableMb: number;
};

/** What this phone can actually give a model, in MB. */
export function usableMb(profile: Profile): number {
  return Math.max(512, profile.memoryGb * 1024 - profile.budget.reserveMb);
}

/**
 * The weight formats worth trying on this phone, best first.
 *
 * fp16 weights need half-precision arithmetic the WebAssembly build does not
 * have, so on a phone they are not "slower", they are broken: loading one fails
 * outright or runs on an emulated path that is unusable. `fp16` stays in a
 * model's `dtypes` because the download screen has to be able to say what a
 * repository publishes, but the recommender never picks one when a 4- or 8-bit
 * file exists.
 */
export function phoneDtypes(model: ModelInfo): ModelInfo["dtypes"] {
  return model.dtypes.filter((d) => d !== "fp16");
}

/** True when every weight file the repository ships needs fp16. */
export function needsFp16(model: ModelInfo): boolean {
  return model.dtypes.length > 0 && phoneDtypes(model).length === 0;
}

/**
 * How a model looks on this phone, at a format that can actually run here.
 *
 * `modelFit` walks the listed formats best-first and returns the first that
 * fits. If that first fit is fp16 (the only file the repository has, as with
 * Qwen3 4B), there is no phone-runnable format at all, so the model is reported
 * as too large rather than offered and then failed at load time.
 */
export function phoneFit(model: ModelInfo, profile: Profile): ModelFit {
  if (needsFp16(model)) {
    return { ...modelFit(model, profile), fit: "too-large", share: 1 };
  }
  return modelFit(model, profile);
}

function score(model: ModelInfo, role: Role, fit: ModelFit, profile: Profile): number {
  let s = 0;
  // A model that runs well in the remaining memory beats one that only just
  // squeezes in, because page thrashing turns a 10-second answer into a minute.
  s += fit.fit === "easy" ? 30 : 8;
  // Capability coverage, weighted by the order the role lists them.
  role.needs.forEach((cap, i) => {
    if (model.capabilities.includes(cap)) s += 12 - i * 2;
  });
  // A little for breadth, so a model good at more things wins a tie.
  s += Math.min(model.capabilities.length, 6) * 0.5;
  // The role's own preference list.
  s += role.prefers.includes(model.kind) ? 5 : 0;
  // Smaller models answer sooner, which matters more the slower the phone is.
  if (profile.tier === "tiny" || profile.tier === "small") {
    s += model.params <= 1 ? 4 : model.params <= 3 ? 0 : -3;
  }
  // Bigger models are better when the phone can hold them. Capped: a 4B phone
  // model is not meaningfully worse than a 7B one for the jobs here, and the
  // cap stops size alone deciding the ranking.
  s += Math.min(model.params, 4) * 1.5;
  // An abliterated model is not the right default for a chat question: it is the
  // right choice only when the person asked for an uncensored role.
  if (model.kind === "uncensored" && !role.needs.includes("uncensored")) s -= 6;
  // Vision models are for the Images role; everywhere else they waste memory.
  if (model.kind === "vision" && !role.needs.includes("vision")) s -= 8;
  return s;
}

/**
 * Can this model do this job at all?
 *
 * The first capability a role lists is the one that defines the job. A model
 * without it cannot do the job, however well it fits: a 0.5B coder is not a
 * security reviewer. Once the defining capability is there, a model that has at
 * least half of the rest is a `good` match; one missing most of them is `weak`.
 */
export function verdictFor(model: ModelInfo, role: Role): { verdict: Verdict; missing: CapabilityId[] } {
  const missing = role.needs.filter((c) => !model.capabilities.includes(c));
  if (role.needs.length === 0) return { verdict: "best", missing };
  const hasDefining = model.capabilities.includes(role.needs[0]);
  if (!hasDefining) return { verdict: "weak", missing };
  const present = role.needs.length - missing.length;
  if (missing.length === 0) return { verdict: "best", missing };
  return { verdict: present * 2 >= role.needs.length ? "good" : "weak", missing };
}

const describeFit = (fit: ModelFit) => (fit.fit === "easy" ? "comfortably" : "with a tight memory margin (slower replies)");

function explain(model: ModelInfo, fit: ModelFit, verdict: Verdict, missing: CapabilityId[], usable: number): Suggestion {
  const base = { model, fit, verdict, missing, usableMb: usable };
  if (verdict === "too-large") {
    return {
      ...base,
      why: `${model.name} needs about ${Math.round(fit.neededMb)} MB; this phone can give a model about ${Math.round(usable)} MB.`,
    };
  }
  if (verdict === "best") {
    return {
      ...base,
      why: `${model.name} is a ${KIND_LABEL[model.kind].toLowerCase()} model tagged for everything this job needs, and fits ${describeFit(fit)}.`,
    };
  }
  if (verdict === "good") {
    return {
      ...base,
      why: `${model.name} fits ${describeFit(fit)} and handles most of this job; it is not tagged for ${missing
        .map((c) => CAPABILITY_LABEL[c].toLowerCase())
        .join(", ")}.`,
    };
  }
  return {
    ...base,
    why: `${model.name} fits ${describeFit(fit)} but is a weak match for this job — expect shallow answers.`,
  };
}

/** Scores every model for a role on this phone and returns them best first. */
export function rank(role: Role, profile: Profile, pool: ModelInfo[] = MODELS): Suggestion[] {
  const usable = usableMb(profile);
  const rows = pool.map((model) => {
    const fit = phoneFit(model, profile);
    const { verdict: jobVerdict, missing } = verdictFor(model, role);
    const verdict: Verdict = fit.fit === "too-large" ? "too-large" : jobVerdict;
    return { model, fit, verdict, missing, usable, points: verdict === "too-large" ? 0 : score(model, role, fit, profile) };
  });
  // Points decide among the models that can do the job, because the score
  // already counts how well the model fits: a tight fit loses to an easy one by
  // more than one capability tag is worth, which is what keeps a 1.5B coder
  // from being suggested for a 2 GB phone when the 0.5B one fits comfortably.
  // "Weak" and "does not fit" come after, in that order.
  const order: Record<Verdict, number> = { best: 0, good: 0, weak: 1, "too-large": 2 };
  rows.sort(
    (a, b) =>
      order[a.verdict] - order[b.verdict] ||
      b.points - a.points ||
      a.fit.share - b.fit.share ||
      a.model.params - b.model.params,
  );
  return rows.map((r) => explain(r.model, r.fit, r.verdict, r.missing, r.usable));
}

/** The single best model for a role on this phone. */
export function suggest(role: Role, profile: Profile, pool: ModelInfo[] = MODELS): Suggestion | null {
  return rank(role, profile, pool).find((s) => s.verdict !== "too-large") ?? null;
}

/** Scores one particular model for a role. */
export function assess(model: ModelInfo, role: Role, profile: Profile): Suggestion {
  return rank(role, profile, [model])[0];
}

/**
 * What would make this role genuinely good, that this phone cannot hold.
 * Used for the honest line: "a phone with more memory would manage X".
 */
export function wantedFor(role: Role, profile: Profile, pool: ModelInfo[] = MODELS): ModelInfo | null {
  if (role.needs.length === 0) return null;
  const alreadyGood = rank(role, profile, pool).some((s) => s.verdict === "best" && s.fit.fit === "easy");
  if (alreadyGood) return null;
  const outside = pool
    .filter((m) => !needsFp16(m)) // no phone can run fp16, so a bigger phone would not help
    .filter((m) => phoneFit(m, profile).fit === "too-large")
    .filter((m) => role.needs.every((c) => m.capabilities.includes(c)))
    .sort((a, b) => a.params - b.params);
  return outside[0] ?? null;
}

export type Covered = {
  /** Roles this model is the best or a good choice for, on this phone. */
  roles: Role[];
  /** A one-line honest summary. */
  line: string;
};

/**
 * Which roles a given model is good for here, for the model card. This is what
 * answers "I picked this model, what will it actually do for me".
 */
export function rolesFor(model: ModelInfo, profile: Profile, roles: Role[]): Covered {
  const fit = phoneFit(model, profile);
  if (fit.fit === "too-large") {
    return {
      roles: [],
      line: `Needs about ${Math.round(fit.neededMb)} MB, which is more than this phone can give a model.`,
    };
  }
  const good: Role[] = [];
  const partly: string[] = [];
  for (const role of roles) {
    if (role.needs.length === 0) continue;
    const { verdict } = verdictFor(model, role);
    if (verdict === "best") good.push(role);
    else if (verdict === "good") partly.push(role.name);
  }
  if (good.length) return { roles: good, line: `Good for: ${good.map((r) => r.name).join(", ")}.` };
  if (partly.length) return { roles: [], line: `Partly works for: ${partly.join(", ")}. Expect shallower answers.` };
  return { roles: [], line: "No role in the list is a match for this model." };
}

export { modelFit };

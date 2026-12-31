/** How a model compares with the memory in this computer. Browser-safe. */

export type Fit = "easy" | "tight" | "too-large";

/** Roughly the weights, plus room for the conversation and the engine itself. */
export const memoryNeeded = (fileBytes: number) =>
  fileBytes * 1.05 + 100e6 + Math.min(250e6, fileBytes * 0.3);

export function fitFor(fileBytes: number, totalMemory: number): Fit {
  const share = memoryNeeded(fileBytes) / totalMemory;
  // Half the memory leaves the other half for the system and a browser.
  if (share <= 0.5) return "easy";
  if (share <= 0.75) return "tight";
  return "too-large";
}

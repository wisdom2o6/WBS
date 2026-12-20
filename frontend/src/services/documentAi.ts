import type { Block, BlockKind, Document } from "../types/workspace";

export type AiAction = "write" | "continue" | "rewrite" | "summarize" | "translate";
export type AiScope = "none" | "selection" | "document";
export type AiSelection = {
  blockId: string;
  kind: BlockKind;
  original: string;
  start: number;
  end: number;
};

export const AI_TEXT_LIMIT = 12000;
export const AI_INSTRUCTION_LIMIT = 2000;
export const aiLanguages = [
  ["en", "English"], ["vi", "Vietnamese"], ["ja", "Japanese"],
  ["ko", "Korean"], ["zh", "Simplified Chinese"], ["fr", "French"],
] as const;

export function selectionText(selection: AiSelection | null): string {
  return selection ? selection.original.slice(selection.start, selection.end) : "";
}

/** Send only textual content, never embedded image URLs, Canvas IDs or workspace data. */
export function documentAiText(doc: Document): string {
  return [
    doc.title, doc.description,
    ...doc.blocks.filter((block) => !["image", "canvas", "divider"].includes(block.kind)).map((block) => block.text),
  ].filter((text) => text.trim()).join("\n\n");
}

export function aiSource(scope: AiScope, doc: Document, selection: AiSelection | null): string {
  if (scope === "selection") return selectionText(selection);
  if (scope === "document") return documentAiText(doc);
  return "";
}

export function selectionIsCurrent(doc: Document, selection: AiSelection | null): boolean {
  return !!selection && doc.blocks.some((block) =>
    block.id === selection.blockId && block.kind === selection.kind && block.text === selection.original);
}

/** Pure edit helper. Whole-document suggestions append; replacement is limited to the selected text. */
export function applyAiText(
  latest: Document,
  captured: Document,
  selection: AiSelection | null,
  scope: AiScope,
  text: string,
  operation: "insert" | "replace",
  newId: () => string,
): Block[] {
  const output = text.trim();
  if (!output || latest.id !== captured.id) throw new Error("No applicable AI result.");
  if (scope === "document" && documentAiText(latest) !== documentAiText(captured)) {
    throw new Error("The document changed while AI was open. Reopen AI and try again.");
  }
  if (scope === "selection" && !selectionIsCurrent(latest, selection)) {
    throw new Error("The selected text changed. Reopen AI and try again.");
  }
  if (operation === "replace") {
    if (scope !== "selection" || !selection || !selectionText(selection).trim()) {
      throw new Error("Select text before replacing it.");
    }
    const { blockId, start, end } = selection;
    return latest.blocks.map((block) => block.id === blockId
      ? { ...block, text: block.text.slice(0, start) + output + block.text.slice(end) }
      : block);
  }
  const newBlocks: Block[] = output.split(/\n\s*\n/).filter((part) => part.trim())
    .map((part) => ({ id: newId(), kind: "paragraph", text: part.trim() }));
  const blocks = [...latest.blocks];
  const index = scope === "selection" && selection
    ? blocks.findIndex((block) => block.id === selection.blockId) + 1 : blocks.length;
  blocks.splice(index, 0, ...newBlocks);
  return blocks;
}

export async function generateDocumentAi(
  apiBase: string, docId: string, headers: HeadersInit,
  request: { action: AiAction; text: string; instruction: string; targetLanguage: string; consent: boolean },
  signal: AbortSignal,
): Promise<string> {
  const response = await fetch(`${apiBase}/documents/${encodeURIComponent(docId)}/ai`, {
    method: "POST", headers, body: JSON.stringify(request), signal,
  });
  if (!response.ok) {
    const error = await response.json().catch(() => null) as { message?: string } | null;
    throw new Error(error?.message || (response.status === 401 || response.status === 403
      ? "You need edit permission to use AI." : `AI request failed (HTTP ${response.status}).`));
  }
  const data = await response.json() as { text?: string };
  if (typeof data.text !== "string" || !data.text.trim()) throw new Error("AI returned no text.");
  return data.text;
}

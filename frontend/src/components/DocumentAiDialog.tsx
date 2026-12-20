import { useEffect, useRef, useState } from "react";
import type { Document } from "../types/workspace";
import {
  aiLanguages, aiSource, AI_INSTRUCTION_LIMIT, AI_TEXT_LIMIT,
  generateDocumentAi, selectionText,
} from "../services/documentAi";
import type { AiAction, AiScope, AiSelection } from "../services/documentAi";
import { Button, Field, Modal, Notice, Select, Textarea } from "./ui";

const actionOptions: [AiAction, string][] = [
  ["write", "Write"], ["continue", "Continue writing"], ["rewrite", "Rewrite"],
  ["summarize", "Summarize"], ["translate", "Translate"],
];

export function DocumentAiDialog({ captured, selection, demo, apiBase, headers, onClose, onApply }: {
  captured: Document;
  selection: AiSelection | null;
  demo: boolean;
  apiBase: string;
  headers: () => HeadersInit;
  onClose: () => void;
  onApply: (scope: AiScope, text: string, operation: "insert" | "replace") => void;
}) {
  const hasSelection = !!selectionText(selection).trim();
  const [action, setAction] = useState<AiAction>(hasSelection ? "rewrite" : "write");
  const [scope, setScope] = useState<AiScope>(hasSelection ? "selection" : "none");
  const [instruction, setInstruction] = useState("");
  const [language, setLanguage] = useState("en");
  const [consent, setConsent] = useState(false);
  const [result, setResult] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);

  const source = aiSource(scope, captured, selection);
  const tooLong = source.length > AI_TEXT_LIMIT;
  const ready = !demo && !busy && consent && !tooLong &&
    (action === "write" ? !!instruction.trim() : !!source.trim());

  const reset = () => { setResult(""); setError(""); setConsent(false); };
  const changeAction = (value: AiAction) => {
    setAction(value);
    setScope(value === "write" ? "none" : hasSelection ? "selection" : "document");
    reset();
  };
  const generate = async () => {
    if (!ready || pending.current) return;
    setBusy(true);
    setResult("");
    setError("");
    const controller = new AbortController();
    pending.current = controller;
    const timeout = setTimeout(() => controller.abort("timeout"), 70_000);
    try {
      const text = await generateDocumentAi(apiBase, captured.id, headers(), {
        action, text: source, instruction: action === "write" ? instruction : "",
        targetLanguage: language, consent,
      }, controller.signal);
      if (!controller.signal.aborted) setResult(text);
    } catch (err) {
      if (!controller.signal.aborted || controller.signal.reason === "timeout") {
        setError(controller.signal.reason === "timeout" ? "AI took too long. Try again."
          : err instanceof Error ? err.message : "AI request failed.");
      }
    } finally {
      clearTimeout(timeout);
      if (pending.current === controller) {
        pending.current = null;
        if (!controller.signal.aborted || controller.signal.reason === "timeout") setBusy(false);
      }
    }
  };
  const apply = (operation: "insert" | "replace") => {
    try { onApply(scope, result, operation); }
    catch (err) { setError(err instanceof Error ? err.message : "Unable to apply AI text."); }
  };

  return (
    <Modal title="WBS AI · Documents" onClose={onClose} wide>
      <div className="form-stack document-ai-dialog">
        {demo && <Notice>AI generation requires a signed-in workspace and a configured backend. Demo never sends data to the provider.</Notice>}
        <Field label="AI action">
          <Select value={action} disabled={busy} onChange={(e) => changeAction(e.target.value as AiAction)}>
            {actionOptions.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </Select>
        </Field>
        <Field label="Document context" hint={scope === "none" ? "Only your writing instructions will be sent." : `${source.length.toLocaleString()} / ${AI_TEXT_LIMIT.toLocaleString()} characters`}>
          <Select value={scope} disabled={busy} onChange={(e) => { setScope(e.target.value as AiScope); reset(); }}>
            {action === "write" && <option value="none">No document context</option>}
            {hasSelection && <option value="selection">Selected text</option>}
            <option value="document">Entire document (text only)</option>
          </Select>
        </Field>
        {scope !== "none" && <details className="document-ai-source">
          <summary>Review text that will be sent</summary>
          <pre>{source || "No text available."}</pre>
        </details>}
        {tooLong && <Notice tone="error">Select a shorter passage. Text above the limit is not sent or truncated.</Notice>}
        {action === "write" && <Field label="Writing instructions">
          <Textarea rows={4} maxLength={AI_INSTRUCTION_LIMIT} disabled={busy} value={instruction}
            placeholder="Describe the content, language and tone..."
            onChange={(e) => { setInstruction(e.target.value); reset(); }} />
        </Field>}
        {action === "translate" && <Field label="Translate to">
          <Select value={language} disabled={busy} onChange={(e) => { setLanguage(e.target.value); reset(); }}>
            {aiLanguages.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </Select>
        </Field>}
        <label className="document-ai-consent">
          <input type="checkbox" checked={consent} disabled={busy || demo}
            onChange={(e) => { setConsent(e.target.checked); setResult(""); }} />
          <span>I agree to send this source text and/or instructions to Google Gemini for this request. Avoid confidential content.</span>
        </label>
        {error && <Notice tone="error">{error}</Notice>}
        {result && <Field label="AI result · Review before applying">
          <Textarea rows={8} value={result} onChange={(e) => setResult(e.target.value)} />
        </Field>}
        <div className="modal-actions document-ai-actions">
          <Button onClick={onClose}>{result ? "Discard" : "Close"}</Button>
          <Button icon="refresh" loading={busy} disabled={!ready} variant={result ? "secondary" : "primary"} onClick={generate}>
            {busy ? "Generating…" : result ? "Regenerate" : "Generate"}
          </Button>
          {!!result.trim() && <>
            {scope === "selection" && <Button onClick={() => apply("replace")}>Replace selection</Button>}
            <Button variant="primary" icon="plus" onClick={() => apply("insert")}>
              {scope === "selection" ? "Insert after selection" : "Append to document"}
            </Button>
          </>}
        </div>
      </div>
    </Modal>
  );
}

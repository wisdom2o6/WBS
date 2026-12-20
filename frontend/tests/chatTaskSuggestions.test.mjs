import assert from "node:assert/strict";
import test from "node:test";
import { buildApplyPayloadFromDrafts } from "../src/services/chatTaskSuggestions.ts";

test("buildApplyPayloadFromDrafts filters removed items and trims fields", () => {
  const payload = buildApplyPayloadFromDrafts([
    {
      suggestionKey: "chat:111",
      title: "  Viết test  ",
      description: "  Kiểm tra API  ",
      assigneeId: "u-1",
      due: " 2026-12-25 ",
      sources: [{ id: "m1", sender: "Trí", timestamp: "10:00" }],
    },
    {
      suggestionKey: "chat:222",
      title: "Task bị bỏ",
      description: "",
      assigneeId: "",
      due: "",
      sources: [],
      removed: true,
    },
    {
      suggestionKey: "chat:333",
      title: "Task chưa giao",
      description: "",
      assigneeId: "",
      due: "",
      sources: [{ id: "m2", sender: "Lan", timestamp: "10:05" }],
    },
  ]);

  assert.equal(payload.length, 2);
  assert.deepEqual(payload[0], {
    suggestionKey: "chat:111",
    title: "Viết test",
    description: "Kiểm tra API",
    assigneeId: "u-1",
    due: "2026-12-25",
    sourceIds: ["m1"],
  });
  assert.equal(payload[1].assigneeId, null);
  assert.deepEqual(payload[1].sourceIds, ["m2"]);
});

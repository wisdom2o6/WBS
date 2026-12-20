import assert from "node:assert/strict";
import test from "node:test";
import {
  CHAT_SUMMARY_EMPTY_LABEL,
  CHAT_SUMMARY_MESSAGE_CHAR_LIMIT,
  formatChatSummaryAsText,
  prepareSummaryPayload,
} from "../src/services/chatSummary.ts";

test("prepareSummaryPayload skips deleted and empty messages and keeps latest limit", () => {
  const input = [
    { id: "m1", sender: "An", timestamp: "09:00", text: "[Tin nhắn đã bị xóa]" },
    { id: "m2", sender: "Bình", timestamp: "09:01", text: "Nội dung đã xóa", deleted: true },
    { id: "m3", sender: "Chi", timestamp: "09:02", text: "   " },
    ...Array.from({ length: 25 }, (_, i) => ({
      id: `ok-${i + 1}`,
      sender: "Minh",
      timestamp: `10:${String(i).padStart(2, "0")}`,
      text: `Tin nhắn ${i + 1}`,
    })),
  ];

  const result = prepareSummaryPayload(input, 20);
  assert.equal(result.deletedCount, 2);
  assert.equal(result.messages.length, 20);
  assert.equal(result.messages[0].id, "ok-6");
  assert.equal(result.messages[19].id, "ok-25");
  assert.equal(result.error, null);
});

test("prepareSummaryPayload reports empty chat cleanly", () => {
  const result = prepareSummaryPayload(
    [{ id: "d1", sender: "An", timestamp: "09:00", text: "x", deleted: true }],
    20,
  );
  assert.equal(result.messages.length, 0);
  assert.equal(result.deletedCount, 1);
  assert.equal(result.totalChars, 0);
  assert.equal(result.error, null);
});

test("prepareSummaryPayload rejects oversized message and oversized total length", () => {
  const tooLongSingle = prepareSummaryPayload(
    [
      {
        id: "m1",
        sender: "An",
        timestamp: "09:00",
        text: "a".repeat(CHAT_SUMMARY_MESSAGE_CHAR_LIMIT + 1),
      },
    ],
    20,
  );
  assert.match(tooLongSingle.error ?? "", /2\.000/);

  const tooLongTotal = prepareSummaryPayload(
    Array.from({ length: 13 }, (_, i) => ({
      id: `m${i}`,
      sender: "An",
      timestamp: "09:00",
      text: "b".repeat(2000),
    })),
    20,
  );
  assert.match(tooLongTotal.error ?? "", /24\.000/);
});

test("formatChatSummaryAsText prints empty placeholder and verified source refs", () => {
  const formatted = formatChatSummaryAsText({
    overview: "",
    decisions: [
      {
        text: "Chốt PostgreSQL",
        sources: [{ id: "12345678-aaaa-bbbb-cccc-ddddeeeeffff", sender: "Minh", timestamp: "10:00" }],
      },
    ],
    actionItems: [],
    openIssues: [],
    messageCount: 1,
  });

  assert.ok(formatted.includes(CHAT_SUMMARY_EMPTY_LABEL));
  assert.ok(formatted.includes("Quyết định đã thống nhất:\n- Chốt PostgreSQL (Nguồn: Minh 10:00 [12345678])"));
  assert.ok(formatted.includes(`Việc cần làm:\n- ${CHAT_SUMMARY_EMPTY_LABEL}`));
  assert.ok(formatted.includes(`Vấn đề chưa giải quyết:\n- ${CHAT_SUMMARY_EMPTY_LABEL}`));
});

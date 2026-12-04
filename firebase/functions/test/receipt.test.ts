import { describe, expect, it } from "vitest";
import type { GoogleGenAI } from "@google/genai";
import { MAX_IMAGE_CHARS, normalizeDate, parseReceipt, readReceiptFrom, readReceiptWithGemini, validateRequest } from "../src/receipt";

describe("receipt reading: requests", () => {
  it("accepts a household and a Base64 picture", () => {
    expect(validateRequest({ householdId: "h1", image: "QUJD" })).toEqual({ householdId: "h1", image: "QUJD", mimeType: "image/jpeg" });
    expect(validateRequest({ householdId: "h1", image: "QUJD", mimeType: "image/png" })).toMatchObject({ mimeType: "image/png" });
    // the receipt's own PDF, a few MB
    expect(validateRequest({ householdId: "h1", image: "A".repeat(5_000_000), mimeType: "application/pdf" })).toMatchObject({ mimeType: "application/pdf" });
  });

  it("refuses what is not a receipt photo", () => {
    expect(typeof validateRequest({ image: "QUJD" })).toBe("string");
    expect(typeof validateRequest({ householdId: "a/b", image: "QUJD" })).toBe("string");
    expect(typeof validateRequest({ householdId: "h1" })).toBe("string");
    expect(typeof validateRequest({ householdId: "h1", image: "not base64!" })).toBe("string");
    expect(typeof validateRequest({ householdId: "h1", image: "A".repeat(MAX_IMAGE_CHARS + 1) })).toBe("string");
    expect(typeof validateRequest({ householdId: "h1", image: "QUJD", mimeType: "application/zip" })).toBe("string");
    expect(typeof validateRequest(null)).toBe("string");
  });
});

describe("receipt reading: dates", () => {
  it("reads Israeli day-first dates and ISO", () => {
    expect(normalizeDate("27/11/26")).toBe("2026-11-27");
    expect(normalizeDate("27.11.2026 18:42")).toBe("2026-11-27");
    expect(normalizeDate("2026-11-27")).toBe("2026-11-27");
    expect(normalizeDate("5-1-2026")).toBe("2026-01-05");
  });
  it("refuses what is not a day", () => {
    expect(normalizeDate("31/02/2026")).toBeNull();
    expect(normalizeDate("")).toBeNull();
    expect(normalizeDate(undefined)).toBeNull();
    expect(normalizeDate("אתמול")).toBeNull();
  });
});

describe("receipt reading: the model's answer", () => {
  const answer = JSON.stringify({
    store: " רמי לוי  תלפיות ",
    date: "27/11/2026",
    total: 112.4,
    lines: [
      { rawName: "חלב תנובה 3% 1ל", name: "חלב", variant: "3%", amount: 2, unit: "piece", lineTotal: 13.8, category: "DAIRY" },
      { rawName: "עגבניות", name: "עגבניות", variant: "", amount: 0.532, unit: "kilogram", lineTotal: 6.4, category: "PRODUCE" },
      { rawName: "הנחת מבצע", name: "הנחה", variant: "", amount: 0, unit: "none", lineTotal: -3, category: "OTHER" },
      { rawName: "", name: "", variant: "", amount: 1, unit: "piece", lineTotal: 1, category: "OTHER" },
      { rawName: "מוזר", name: "מוזר", variant: "", amount: -4, unit: "banana", lineTotal: 0, category: "SPACESHIPS" },
    ],
  });

  it("is cleaned: names trimmed, empty lines dropped, bad amounts, units and categories ignored", () => {
    const r = parseReceipt(answer)!;
    expect(r.store).toBe("רמי לוי תלפיות");
    expect(r.date).toBe("2026-11-27");
    expect(r.total).toBe(112.4);
    expect(r.lines.map((l) => l.name)).toEqual(["חלב", "עגבניות", "הנחה", "מוזר"]);
    expect(r.lines[0]).toMatchObject({ variant: "3%", amount: 2, unit: "piece", lineTotal: 13.8, category: "DAIRY" });
    expect(r.lines[2].lineTotal).toBe(-3); // kept: the app skips discount lines itself
    expect(r.lines[3]).toMatchObject({ amount: null, unit: null, lineTotal: null, category: "OTHER" });
  });

  it("keeps the item count the receipt states, and drops nonsense", () => {
    const make = (itemCount: unknown) => parseReceipt(JSON.stringify({ store: "", date: "", total: 0, itemCount, lines: [] }))!.itemCount;
    expect(make(85)).toBe(85);
    expect(make(0)).toBeNull();
    expect(make(-3)).toBeNull();
    expect(make(2.5)).toBeNull();
    expect(make("85")).toBeNull();
    expect(make(99999)).toBeNull();
  });

  it("is null when it is not the expected JSON", () => {
    expect(parseReceipt(undefined)).toBeNull();
    expect(parseReceipt("not json")).toBeNull();
    expect(parseReceipt(JSON.stringify({ store: "x" }))).toBeNull();
  });

  it("an unreadable total and date are null, not zero", () => {
    const r = parseReceipt(JSON.stringify({ store: "", date: "", total: 0, lines: [] }))!;
    expect(r).toEqual({ store: null, date: null, total: null, itemCount: null, lines: [] });
  });
});

describe("receipt reading: Gemini call", () => {
  it("sends the picture inline and asks for JSON", async () => {
    let seen: any;
    const ai = {
      models: {
        generateContent: async (args: unknown) => {
          seen = args;
          return { text: JSON.stringify({ store: "", date: "", total: 0, lines: [{ rawName: "לחם", name: "לחם", variant: "", amount: 1, unit: "piece", lineTotal: 8, category: "BAKERY" }] }) };
        },
      },
    } as unknown as GoogleGenAI;
    const r = await readReceiptWithGemini(ai, "m", "QUJD", "image/jpeg");
    expect(r!.lines[0].name).toBe("לחם");
    expect(seen.contents[0].parts[0]).toEqual({ inlineData: { mimeType: "image/jpeg", data: "QUJD" } });
    expect(seen.config.responseMimeType).toBe("application/json");
    expect(seen.config.temperature).toBe(0);
  });

  it("gives the text of a receipt page as text, fenced as data", async () => {
    let seen: any;
    const ai = {
      models: {
        generateContent: async (args: unknown) => {
          seen = args;
          return { text: JSON.stringify({ store: "רמי לוי", date: "2026-11-27", total: 8.9, lines: [{ rawName: "לחם", name: "לחם", variant: "", amount: 1, unit: "piece", lineTotal: 8.9, category: "BAKERY" }] }) };
        },
      },
    } as unknown as GoogleGenAI;
    const r = await readReceiptFrom(ai, "m", { kind: "text", text: "לחם | 1 | 8.90" });
    expect(r!.store).toBe("רמי לוי");
    expect(seen.contents[0].parts[0].text).toBe("The receipt page, as text:\n<receipt>לחם | 1 | 8.90</receipt>");
    expect(seen.contents[0].parts[0].inlineData).toBeUndefined();
  });
});

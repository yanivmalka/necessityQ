import { describe, expect, it } from "vitest";
import { MAX_HISTORY, MAX_LIST_LINES, MAX_SENTENCE, isThinkingRejected, parseVoiceAnswer, validateVoiceRequest, voiceUserMessage, voiceWithGemini } from "../src/voice";

describe("voice assistant: requests", () => {
  it("keeps the sentence, the list and the last exchanges", () => {
    const r = validateVoiceRequest({
      householdId: "h1",
      sentence: "  מה צריך   לשקשוקה? ",
      list: [{ name: "חלב", amount: "2 ליטר" }, { name: "" }, { name: "לחם", bought: true }],
      history: Array.from({ length: 10 }, (_, i) => ({ said: `משפט ${i}`, answer: "בסדר" })),
      people: 4,
    });
    expect(typeof r).toBe("object");
    if (typeof r === "string") return;
    expect(r.sentence).toBe("מה צריך לשקשוקה?");
    expect(r.list).toEqual([
      { name: "חלב", amount: "2 ליטר", bought: false, missing: false, category: "OTHER" },
      { name: "לחם", amount: null, bought: true, missing: false, category: "OTHER" },
    ]);
    expect(r.history).toHaveLength(MAX_HISTORY);
    expect(r.history[0].said).toBe("משפט 4");
  });

  it("refuses what it can't use, and trims a long list", () => {
    expect(typeof validateVoiceRequest({ sentence: "חלב" })).toBe("string");
    expect(typeof validateVoiceRequest({ householdId: "h1", sentence: " " })).toBe("string");
    expect(typeof validateVoiceRequest({ householdId: "h1", sentence: "א".repeat(MAX_SENTENCE + 1) })).toBe("string");
    const r = validateVoiceRequest({ householdId: "h1", sentence: "מה ברשימה", list: Array.from({ length: 200 }, (_, i) => ({ name: `פריט ${i}` })) });
    expect(typeof r !== "string" && r.list.length).toBe(MAX_LIST_LINES);
  });

  it("what was said and the list are fenced as data", () => {
    const r = validateVoiceRequest({ householdId: "h1", sentence: "תוסיף", list: [{ name: "חלב", missing: true }] });
    if (typeof r === "string") throw new Error(r);
    const m = voiceUserMessage(r);
    expect(m).toContain("<said>תוסיף</said>");
    expect(m).toContain("- חלב {OTHER} [missing]");
    expect(m).toContain("(this is the first sentence)");
    expect(m).toContain("preparing the list");
    expect(m).toContain("No saved recipes.");
  });
});

describe("voice assistant: answers", () => {
  it("reads actions, drops unknown kinds and duplicates", () => {
    const a = parseVoiceAnswer(JSON.stringify({
      reply: " הוספתי עגבניות וביצים. ",
      end: false,
      actions: [
        { kind: "add", name: "עגבניות", variant: "", amount: 0, unit: "none", category: "PRODUCE" },
        { kind: "add", name: "עגבניות", variant: "", amount: 0, unit: "none", category: "PRODUCE" },
        { kind: "delete_everything", name: "חלב" },
        { kind: "remove", name: "מלפפונים", variant: "", amount: 0, unit: "none", category: "PRODUCE" },
      ],
    }));
    expect(a?.reply).toBe("הוספתי עגבניות וביצים.");
    expect(a?.actions.map((x) => `${x.kind}:${x.item.name}`)).toEqual(["add:עגבניות", "remove:מלפפונים"]);
    expect(a?.actions[0].item.amount).toBeNull();
  });

  it("reads app actions: a known screen, a recipe, a note with its text; drops what does nothing", () => {
    const base = { name: "", variant: "", amount: 0, unit: "none", category: "OTHER", text: "" };
    const a = parseVoiceAnswer(JSON.stringify({
      reply: "בסדר",
      end: false,
      actions: [
        { ...base, kind: "open", text: "PRICES" },
        { ...base, kind: "open", text: "ACCOUNT_DELETE" },
        { ...base, kind: "recipe", text: "שקשוקה" },
        { ...base, kind: "note", name: "חלב", text: "3%" },
        { ...base, kind: "note", name: "לחם" },
        { ...base, kind: "quantity", name: "ביצים" },
        { ...base, kind: "quantity", name: "חלב", amount: 2, unit: "liter" },
        { ...base, kind: "finish_shopping" },
      ],
    }));
    expect(a?.actions.map((x) => `${x.kind}:${x.item.name}:${x.text ?? ""}`)).toEqual([
      "quantity:חלב:", "note:חלב:3%", "open::PRICES", "recipe::שקשוקה", "finish_shopping::",
    ]);
  });

  it("reads a change of the voice, and drops an unknown one", () => {
    const base = { name: "", variant: "", amount: 0, unit: "none", category: "OTHER", text: "" };
    const a = parseVoiceAnswer(JSON.stringify({
      reply: "",
      end: false,
      actions: [{ ...base, kind: "voice", text: "SLOWER" }, { ...base, kind: "voice", text: "LOUDER" }],
    }));
    expect(a?.actions.map((x) => `${x.kind}:${x.text ?? ""}`)).toEqual(["voice:SLOWER"]);
  });

  it("reads a price question for the app to answer: the product, its brand, the amount, and 'where' (no reply needed)", () => {
    const base = { name: "", variant: "", amount: 0, unit: "none", category: "OTHER", text: "" };
    const a = parseVoiceAnswer(JSON.stringify({
      reply: "",
      end: false,
      actions: [
        { ...base, kind: "price", name: "חלב", variant: "3% תנובה", amount: 2, unit: "liter", category: "DAIRY" },
        { ...base, kind: "price", name: "ביצים", text: "WHERE" },
        { ...base, kind: "price", name: "" },
        { ...base, kind: "price", name: "קוטג'", amount: 3 },
        { ...base, kind: "price", name: "לחם" },
      ],
    }));
    expect(a?.actions.map((x) => `${x.kind}:${x.item.name}:${x.item.variant ?? ""}:${x.item.amount ?? ""}:${x.item.unit ?? ""}:${x.text ?? ""}`)).toEqual([
      "price:חלב:3% תנובה:2:liter:", "price:ביצים::::WHERE", "price:קוטג'::::",
    ]);
  });

  it("the model is told never to say a price itself", async () => {
    const { VOICE_SYSTEM_PROMPT } = await import("../src/voice");
    expect(VOICE_SYSTEM_PROMPT).toContain("never say a price");
    expect(VOICE_SYSTEM_PROMPT).not.toContain("prices of a specific store");
  });

  it("nothing usable is null", () => {
    expect(parseVoiceAnswer(undefined)).toBeNull();
    expect(parseVoiceAnswer("not json")).toBeNull();
    expect(parseVoiceAnswer(JSON.stringify({ reply: "", actions: [], end: false }))).toBeNull();
    expect(parseVoiceAnswer(JSON.stringify({ reply: "", actions: [], end: true }))?.end).toBe(true);
  });
});

describe("voice assistant: what was not said to it", () => {
  it("an ignored sentence does and says nothing, whatever else came back", () => {
    const a = parseVoiceAnswer(JSON.stringify({
      ignored: true,
      reply: "בתיאבון",
      end: true,
      actions: [{ kind: "add", name: "אוכל", variant: "", amount: 0, unit: "none", category: "OTHER" }],
    }));
    expect(a).toEqual({ actions: [], reply: "", end: false, ignored: true });
  });

  it("an answer is not ignored unless the model says so", () => {
    const a = parseVoiceAnswer(JSON.stringify({ reply: "הוספתי לחם.", end: false, actions: [] }));
    expect(a?.ignored).toBe(false);
  });

  it("the rules teach corrections, exceptions and side talk", async () => {
    const { VOICE_SYSTEM_PROMPT, VOICE_JSON_SCHEMA } = await import("../src/voice");
    expect(VOICE_SYSTEM_PROMPT).toContain("only the last version counts");
    expect(VOICE_SYSTEM_PROMPT).toContain("חוץ מהביצים");
    expect(VOICE_SYSTEM_PROMPT).toContain("set ignored true");
    expect(VOICE_JSON_SCHEMA.required).toContain("ignored");
  });
});


describe("voice assistant: the usual, the regulars and the sections", () => {
  it("keeps the usual amounts, what runs out and each line's section", () => {
    const r = validateVoiceRequest({
      householdId: "h1",
      sentence: "תוסיף חלב כרגיל",
      list: [{ name: "עגבניות", category: "PRODUCE" }, { name: "סבון", category: "NOT_A_SECTION" }],
      usual: [{ name: "חלב", amount: "2 ליטר" }, { name: "" }, { name: "ביצים" }],
      due: Array.from({ length: 100 }, (_, i) => ({ name: `מוצר ${i}` })),
    });
    if (typeof r === "string") throw new Error(r);
    expect(r.list.map((l) => l.category)).toEqual(["PRODUCE", "OTHER"]);
    expect(r.usual).toEqual([{ name: "חלב", amount: "2 ליטר" }, { name: "ביצים", amount: null }]);
    expect(r.due).toHaveLength(60);
    const m = voiceUserMessage(r);
    expect(m).toContain("<usual>\n- חלב (2 ליטר)\n- ביצים\n</usual>");
    expect(m).toContain("- עגבניות {PRODUCE}");
  });

  it("precise mode is told to the model only when the app turns it on", () => {
    const on = validateVoiceRequest({ householdId: "h1", sentence: "תוסיף ביצים", precise: true });
    const off = validateVoiceRequest({ householdId: "h1", sentence: "תוסיף ביצים", precise: "yes" });
    if (typeof on === "string" || typeof off === "string") throw new Error("invalid");
    expect(on.precise).toBe(true);
    expect(off.precise).toBe(false);
    expect(voiceUserMessage(on)).toContain("PRECISE MODE IS ON");
    expect(voiceUserMessage(off)).not.toContain("PRECISE MODE");
  });

  it("conversational style is told to the model only when the app turns it on", () => {
    const on = validateVoiceRequest({ householdId: "h1", sentence: "מה צריך לשקשוקה", chatty: true });
    const off = validateVoiceRequest({ householdId: "h1", sentence: "מה צריך לשקשוקה" });
    if (typeof on === "string" || typeof off === "string") throw new Error("invalid");
    expect(on.chatty).toBe(true);
    expect(off.chatty).toBe(false);
    expect(voiceUserMessage(on)).toContain("CONVERSATIONAL STYLE IS ON");
    expect(voiceUserMessage(off)).not.toContain("CONVERSATIONAL STYLE");
  });

  it("settings are passed with their state, and a setting action keeps its key", () => {
    const r = validateVoiceRequest({
      householdId: "h1", sentence: "תכבה מבצעים",
      settings: [{ key: "FEATURE_PROMOS", label: "מבצעים", on: true }, { key: "bad key", label: "x" }, { key: "PRECISE", label: "" }],
    });
    if (typeof r === "string") throw new Error(r);
    expect(r.settings).toEqual([{ key: "FEATURE_PROMOS", label: "מבצעים", on: true, about: "" }]);
    expect(voiceUserMessage(r)).toContain("- FEATURE_PROMOS: מבצעים (on)");
    const a = parseVoiceAnswer(JSON.stringify({
      ignored: false, reply: "כיביתי את המבצעים.", end: false,
      actions: [{ kind: "setting_off", name: "", text: "FEATURE_PROMOS" }, { kind: "setting_on", name: "", text: "not a key" }],
    }));
    expect(a?.actions).toEqual([{ kind: "setting_off", item: { name: "", variant: null, amount: null, unit: null, category: "OTHER" }, text: "FEATURE_PROMOS" }]);
  });

  it("a setting's description is told to the model, so it can explain it", () => {
    const r = validateVoiceRequest({
      householdId: "h1", sentence: "מה זה מצב מדויק?",
      settings: [{ key: "PRECISE", label: "מצב מדויק", on: false, about: "שואל סוג, חברה וכמות לפני הוספה." }],
    });
    if (typeof r === "string") throw new Error(r);
    expect(voiceUserMessage(r)).toContain("- PRECISE: מצב מדויק (off) — שואל סוג, חברה וכמות לפני הוספה.");
  });

  it("a line is taken back (reopen) and off the favourites (unfavorite)", () => {
    const a = parseVoiceAnswer(JSON.stringify({
      ignored: false, reply: "החזרתי את החלב.", end: false,
      actions: [
        { kind: "reopen", name: "חלב", variant: "", amount: 0, unit: "none", category: "DAIRY", text: "" },
        { kind: "unfavorite", name: "לחם", variant: "", amount: 0, unit: "none", category: "BAKERY", text: "" },
      ],
    }));
    expect(a?.actions.map((x) => [x.kind, x.item.name])).toEqual([["reopen", "חלב"], ["unfavorite", "לחם"]]);
  });

  it("an old app that sends none of them is told nothing is known", () => {
    const r = validateVoiceRequest({ householdId: "h1", sentence: "תוסיף את הקבועים" });
    if (typeof r === "string") throw new Error(r);
    const m = voiceUserMessage(r);
    expect(m).toContain("<usual>\nNot known yet.\n</usual>");
    expect(m).toContain("Nothing is about to run out.");
  });
});

describe("voice assistant: a quick answer", () => {
  const req = validateVoiceRequest({ householdId: "h1", sentence: "מה צריך לשקשוקה?" });
  const answer = JSON.stringify({ ignored: false, reply: "הוספתי ביצים", end: false, actions: [] });

  it("asks the model to think little, so a spoken answer does not time out", async () => {
    const configs: unknown[] = [];
    const ai = { models: { generateContent: async (p: { config: unknown }) => { configs.push(p.config); return { text: answer }; } } };
    const r = await voiceWithGemini(ai as never, "m", req as never);
    expect(r?.reply).toBe("הוספתי ביצים");
    expect(configs).toHaveLength(1);
    expect((configs[0] as { thinkingConfig?: { thinkingLevel?: string } }).thinkingConfig?.thinkingLevel).toBe("LOW");
  });

  it("asks again without the setting when the model refuses it", async () => {
    const configs: Array<{ thinkingConfig?: unknown }> = [];
    const ai = {
      models: {
        generateContent: async (p: { config: { thinkingConfig?: unknown } }) => {
          configs.push(p.config);
          if (p.config.thinkingConfig) throw new Error('{"error":{"code":400,"message":"Thinking level is not supported for this model.","status":"INVALID_ARGUMENT"}}');
          return { text: answer };
        },
      },
    };
    const r = await voiceWithGemini(ai as never, "m", req as never);
    expect(r?.reply).toBe("הוספתי ביצים");
    expect(configs.map((c) => c.thinkingConfig != null)).toEqual([true, false]);
  });

  it("does not hide other errors", async () => {
    expect(isThinkingRejected(new Error('{"code":503,"status":"UNAVAILABLE"}'))).toBe(false);
    expect(isThinkingRejected(new Error("API key not valid"))).toBe(false);
  });
});

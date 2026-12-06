import { describe, expect, it } from "vitest";
import { dropOf, dropsFor } from "../src/priceDrops";
import { SnapshotItem } from "../src/model";

const item = (over: Partial<SnapshotItem>): SnapshotItem => ({
  c: "729", n: "חלב 3%", b: "", q: 1, u: "ליטר", w: false, i: false, p: 5.5, up: null, s: "2026-12-05", lo: 5.5, hi: 6.5,
  h: [["2026-10-01", 6.5], ["2026-12-05", 5.5]], ...over,
});

describe("dropOf", () => {
  it("finds a recent drop and keys it by branch, code and day", () => {
    const d = dropOf("rami_1", item({}), "2026-12-06")!;
    expect(d.key).toBe("rami_1/729/2026-12-05");
    expect(d.body).toBe("חלב 3% ירד ב-15%, מ-₪6.50 ל-₪5.50");
  });
  it("ignores an old drop, a rise, a tiny change and a missing history", () => {
    expect(dropOf("b", item({}), "2026-12-20")).toBeNull();
    expect(dropOf("b", item({ p: 7, h: [["2026-12-01", 6.5], ["2026-12-05", 7]] }), "2026-12-06")).toBeNull();
    expect(dropOf("b", item({ p: 6.3, h: [["2026-12-01", 6.5], ["2026-12-05", 6.3]] }), "2026-12-06")).toBeNull();
    expect(dropOf("b", item({ h: [["2026-12-05", 5.5]] }), "2026-12-06")).toBeNull();
  });
});

describe("dropsFor", () => {
  const items = (b: string) => (b === "a" ? [item({}), item({ c: "1", p: 9, h: [["2026-12-01", 12], ["2026-12-05", 9]] })] : []);
  it("keeps only the chosen products, biggest drop first, without told ones", () => {
    const all = dropsFor({ milk: "729", x: "1" }, ["a", "b"], items, "2026-12-06", new Set());
    expect(all.map((d) => d.code)).toEqual(["1", "729"]);
    expect(dropsFor({ milk: "729" }, ["a"], items, "2026-12-06", new Set()).length).toBe(1);
    expect(dropsFor({ milk: "729" }, ["a"], items, "2026-12-06", new Set(["a/729/2026-12-05"]))).toEqual([]);
  });
});

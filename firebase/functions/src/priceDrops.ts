import { SnapshotItem } from "./model";

/** Same thresholds as the app's PriceDrops (domain): a drop of the last week, at least 5% and 0.5 ₪. */
export const MIN_PERCENT = 0.05;
export const MIN_SHEKELS = 0.5;
export const RECENT_DAYS = 7;

export interface PriceDrop {
  branchId: string;
  code: string;
  name: string;
  previous: number;
  price: number;
  since: string;
  /** one drop is told once: the same key as the app's own alert, so a phone is never told twice */
  key: string;
  title: string;
  body: string;
}

const shekels = (v: number): string => `₪${v.toFixed(2).replace(/\.00$/, "")}`;

function daysBetween(from: string, to: string): number | null {
  const a = Date.parse(`${from}T00:00:00Z`);
  const b = Date.parse(`${to}T00:00:00Z`);
  return Number.isNaN(a) || Number.isNaN(b) ? null : Math.round((b - a) / 86_400_000);
}

/** The recent drop of [item] (its current price began within the last week, lower than the one before), or null. */
export function dropOf(branchId: string, item: SnapshotItem, today: string): PriceDrop | null {
  const h = item.h;
  if (h.length < 2) return null;
  const [since, now] = h[h.length - 1];
  const before = h[h.length - 2][1];
  if (Math.abs(now - item.p) >= 0.005 || before <= 0) return null;
  const age = daysBetween(since, today);
  if (age === null || age < 0 || age > RECENT_DAYS) return null;
  const gap = before - now;
  if (gap < MIN_SHEKELS - 0.005 || gap / before < MIN_PERCENT - 1e-9) return null;
  const pct = Math.round((gap / before) * 100);
  return {
    branchId,
    code: item.c,
    name: item.n,
    previous: before,
    price: now,
    since,
    key: `${branchId}/${item.c}/${since}`,
    title: `ירידת מחיר: ${item.n}`,
    body: `${item.n} ירד ב-${pct}%, מ-${shekels(before)} ל-${shekels(now)}`,
  };
}

/**
 * Drops among the products a household chose ([preferred]: item id → code) at its followed branches. [items] gives
 * the snapshot items of a branch. A code is looked up only in the branch where it exists; drops already
 * [told] (keys) are left out; the biggest drop comes first.
 */
export function dropsFor(
  preferred: Record<string, string>,
  branchIds: string[],
  items: (branchId: string) => SnapshotItem[],
  today: string,
  told: Set<string>,
): PriceDrop[] {
  const codes = new Set(Object.values(preferred));
  const found = new Map<string, PriceDrop>();
  for (const branchId of branchIds) {
    for (const item of items(branchId)) {
      if (!codes.has(item.c)) continue;
      const d = dropOf(branchId, item, today);
      if (d && !told.has(d.key)) found.set(d.key, d);
    }
  }
  return [...found.values()].sort((a, b) => 1 - b.price / b.previous - (1 - a.price / a.previous));
}

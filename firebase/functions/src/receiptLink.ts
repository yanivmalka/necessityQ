/**
 * קישור לקבלה: the digital receipt a supermarket sends by SMS is a web link (https://digi.rami-levy.co.il/…). The
 * server downloads it, so the household does not have to photograph the screen, and hands what came back to the
 * model (receipt.ts): a page as text, a PDF or a picture as the file itself.
 *
 * The server only ever fetches addresses on [ALLOWED_HOSTS], and checks every redirect again: a pasted link cannot
 * make it reach any other address.
 */

/** Receipt providers whose links are read. Add a chain here when its link is known. */
export const ALLOWED_HOSTS = ["digi.rami-levy.co.il"];
export const MAX_LINK_CHARS = 500;
export const MAX_BYTES = 6_000_000;
export const MAX_REDIRECTS = 3;
export const FETCH_TIMEOUT_MS = 15_000;
/** The model gets at most this much text of a page. */
export const MAX_TEXT_CHARS = 60_000;
/** A page with less text than this is an empty shell (built by scripts in the browser): nothing to read. */
export const MIN_TEXT_CHARS = 80;

export type LinkContent =
  | { kind: "text"; text: string }
  | { kind: "file"; data: string; mimeType: "application/pdf" | "image/jpeg" | "image/png" | "image/webp" };

/** The link as a URL on an allowed host, or a reason to refuse it. http is read as https. */
export function validateLink(raw: unknown, hosts: string[] = ALLOWED_HOSTS): URL | string {
  if (typeof raw !== "string") return "url is required";
  const text = raw.trim();
  if (!text) return "url is required";
  if (text.length > MAX_LINK_CHARS) return "url is too long";
  let url: URL;
  try {
    url = new URL(text);
  } catch {
    return "not a link";
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") return "not a web link";
  if (url.username || url.password) return "link must not carry a login";
  if (url.port && url.port !== "443" && url.port !== "80") return "link must not name a port";
  if (!hosts.includes(url.hostname.toLowerCase())) return "this receipt provider is not supported";
  url.protocol = "https:";
  url.port = "";
  return url;
}

/** The request: a household and a link. */
export function validateLinkRequest(data: unknown): { householdId: string; url: URL } | string {
  const d = (data ?? {}) as { householdId?: unknown; url?: unknown };
  if (typeof d.householdId !== "string" || !d.householdId || d.householdId.includes("/")) return "householdId is required";
  const url = validateLink(d.url);
  if (typeof url === "string") return url;
  return { householdId: d.householdId, url };
}

const ENTITIES: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " " };

function decodeEntities(text: string): string {
  return text.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (whole, e: string) => {
    if (e[0] === "#") {
      const code = e[1].toLowerCase() === "x" ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
      return Number.isFinite(code) && code > 0 && code < 0x110000 ? String.fromCodePoint(code) : whole;
    }
    return ENTITIES[e.toLowerCase()] ?? whole;
  });
}

/**
 * A page as the text a person reads: tags removed, rows and blocks on their own lines. Scripts are dropped, except
 * the ones that carry the page's data as JSON (many pages are built from it in the browser): those are appended, as
 * the receipt's lines may be only there.
 */
export function htmlToText(html: string): string {
  const data: string[] = [];
  const withoutScripts = html.replace(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi, (_m, attrs: string, body: string) => {
    const isData = /type\s*=\s*["']?application\/(ld\+)?json/i.test(attrs) || /id\s*=\s*["']?__(NEXT|NUXT)/i.test(attrs);
    if (isData && body.trim()) data.push(body.trim());
    return " ";
  });
  const text = decodeEntities(
    withoutScripts
      .replace(/<style\b[\s\S]*?<\/style>/gi, " ")
      .replace(/<!--[\s\S]*?-->/g, " ")
      .replace(/<\/(p|div|tr|li|h[1-6]|table|section|header|footer)>|<br\s*\/?>/gi, "\n")
      .replace(/<\/t[dh]>/gi, " | ")
      .replace(/<[^>]+>/g, " "),
  )
    .split("\n")
    .map((line) => line.replace(/[ \t]+/g, " ").replace(/(\|\s*)+$/, "").trim())
    .filter(Boolean)
    .join("\n")
    // a price whose agorot sit in their own element ("₪ 15 .90") is one number
    .replace(/(\d)\s+\.(\d{1,2})(?!\d)/g, "$1.$2");
  const combined = data.length ? `${text}\n\n[page data]\n${data.join("\n")}` : text;
  return combined.slice(0, MAX_TEXT_CHARS);
}

/**
 * What the model does not need to read a receipt, and is the customer's: the greeting with their name, the customer
 * details (name, phone, how the receipt was sent), and the card. The text is cut at the customer details, which come
 * after the payment summary.
 */
export function redactReceiptText(text: string): string {
  // not \b: it knows only Latin letters, so it never sees the end of a Hebrew word
  const cut = text.search(/^פרטי לקוח(?!\p{L})/mu);
  const head = cut >= 0 ? text.slice(0, cut) : text;
  return head
    .replace(/^היי [^\n,]{0,40},\s*/m, "")
    .replace(/\S*\*{2,}\d+/g, "")
    .replace(/^.*(?:שם מלא|טלפון|ח\.?פ).*$/gm, "")
    .replace(/\n{3,}/g, "\n\n");
}

async function readCapped(res: Response, cap: number): Promise<Uint8Array | null> {
  const declared = Number(res.headers.get("content-length"));
  if (Number.isFinite(declared) && declared > cap) return null;
  if (!res.body) return new Uint8Array(await res.arrayBuffer());
  const reader = res.body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > cap) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const c of chunks) {
    out.set(c, at);
    at += c.byteLength;
  }
  return out;
}

export type FetchLike = (url: string, init: RequestInit) => Promise<Response>;

/** Why a link could not be read, for the logs and the household. */
export type LinkFailure = "unreachable" | "not-found" | "too-large" | "unsupported" | "empty-page";

/**
 * Downloads the receipt behind [start]. Redirects are followed by hand, each checked against the allowed hosts.
 * Returns the content, or the reason it could not be read.
 */
export async function fetchReceiptLink(start: URL, fetchImpl: FetchLike = fetch as FetchLike): Promise<LinkContent | LinkFailure> {
  let url = start;
  for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
    let res: Response;
    try {
      res = await fetchImpl(url.href, {
        redirect: "manual",
        signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
        headers: {
          accept: "text/html,application/xhtml+xml,application/pdf,image/*;q=0.8,*/*;q=0.5",
          "accept-language": "he-IL,he;q=0.9",
          "user-agent": "Mozilla/5.0 (compatible; necessityQ receipt reader)",
        },
      });
    } catch {
      return "unreachable";
    }
    if (res.status >= 300 && res.status < 400) {
      const location = res.headers.get("location");
      if (!location) return "unreachable";
      const next = validateLink(new URL(location, url).href);
      if (typeof next === "string") return "unreachable";
      url = next;
      continue;
    }
    if (res.status === 404 || res.status === 410) return "not-found";
    if (!res.ok) return "unreachable";

    const type = (res.headers.get("content-type") ?? "").split(";")[0].trim().toLowerCase();
    let bytes: Uint8Array | null;
    try {
      bytes = await readCapped(res, MAX_BYTES);
    } catch {
      return "unreachable"; // cut off, or too slow, while the page was coming
    }
    if (!bytes) return "too-large";
    if (type === "application/pdf" || type === "image/jpeg" || type === "image/png" || type === "image/webp") {
      return { kind: "file", data: Buffer.from(bytes).toString("base64"), mimeType: type };
    }
    if (type === "image/jpg") return { kind: "file", data: Buffer.from(bytes).toString("base64"), mimeType: "image/jpeg" };
    if (type.startsWith("text/") || type === "application/json" || type === "application/xhtml+xml" || type === "") {
      const body = new TextDecoder("utf-8").decode(bytes);
      const text = redactReceiptText(type === "application/json" || type === "text/plain" ? body.slice(0, MAX_TEXT_CHARS) : htmlToText(body));
      return text.replace(/\s+/g, " ").trim().length >= MIN_TEXT_CHARS ? { kind: "text", text } : "empty-page";
    }
    return "unsupported";
  }
  return "unreachable";
}

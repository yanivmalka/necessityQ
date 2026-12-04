import { describe, expect, it } from "vitest";
import { MAX_BYTES, fetchReceiptLink, htmlToText, redactReceiptText, validateLink, validateLinkRequest, type FetchLike } from "../src/receiptLink";

const LINK = "https://digi.rami-levy.co.il/VIXfsKABpGmiVYbEOHf7";

describe("receipt link: which addresses are read", () => {
  it("accepts a link on a supported host, and reads http as https", () => {
    expect((validateLink(LINK) as URL).href).toBe(LINK);
    expect((validateLink(`  ${LINK}  `) as URL).href).toBe(LINK);
    expect((validateLink("http://digi.rami-levy.co.il/abc") as URL).href).toBe("https://digi.rami-levy.co.il/abc");
    expect((validateLink("https://DIGI.rami-levy.co.il/abc") as URL).hostname).toBe("digi.rami-levy.co.il");
  });

  it("refuses every other address, however it is dressed", () => {
    for (const bad of [
      "https://evil.example.com/abc",
      "https://digi.rami-levy.co.il.evil.com/abc",
      "https://evil.com/?https://digi.rami-levy.co.il/abc",
      "https://digi.rami-levy.co.il@evil.com/abc",
      "https://user:pw@digi.rami-levy.co.il/abc",
      "https://digi.rami-levy.co.il:8443/abc",
      "https://169.254.169.254/latest/meta-data",
      "http://localhost:8080/",
      "file:///etc/passwd",
      "ftp://digi.rami-levy.co.il/abc",
      "javascript:alert(1)",
      "not a link",
      "",
      "https://digi.rami-levy.co.il/" + "a".repeat(600),
    ]) expect(typeof validateLink(bad), bad).toBe("string");
    expect(typeof validateLink(undefined)).toBe("string");
    expect(typeof validateLink(42)).toBe("string");
  });

  it("the request needs a household too", () => {
    expect(validateLinkRequest({ householdId: "h1", url: LINK })).toMatchObject({ householdId: "h1" });
    expect(typeof validateLinkRequest({ url: LINK })).toBe("string");
    expect(typeof validateLinkRequest({ householdId: "a/b", url: LINK })).toBe("string");
    expect(typeof validateLinkRequest({ householdId: "h1", url: "https://evil.com/x" })).toBe("string");
  });
});

describe("receipt link: a page as text", () => {
  it("drops scripts and styles, keeps rows on their own lines and decodes entities", () => {
    const html = `<html><head><style>.a{color:red}</style><script>var secret=1</script></head><body>
      <h1>רמי לוי &amp; שות'</h1>
      <table><tr><td>חלב תנובה 3%</td><td>2</td><td>13.80</td></tr><tr><td>לחם</td><td>1</td><td>8.90</td></tr></table>
      <!-- hidden --></body></html>`;
    const text = htmlToText(html);
    expect(text).toContain("רמי לוי & שות'");
    expect(text).toContain("חלב תנובה 3% | 2 | 13.80");
    expect(text).toContain("לחם | 1 | 8.90");
    expect(text).not.toContain("secret");
    expect(text).not.toContain("color:red");
    expect(text).not.toContain("hidden");
  });

  it("keeps the JSON the page is built from", () => {
    const html = `<body><div id="root"></div><script id="__NEXT_DATA__" type="application/json">{"items":[{"name":"חלב","price":6.9}]}</script></body>`;
    const text = htmlToText(html);
    expect(text).toContain("[page data]");
    expect(text).toContain('"name":"חלב"');
  });
});

function fake(routes: Record<string, () => Response>): { fetch: FetchLike; calls: string[] } {
  const calls: string[] = [];
  return {
    calls,
    fetch: async (url) => {
      calls.push(url);
      const route = routes[url];
      if (!route) throw new Error(`unexpected ${url}`);
      return route();
    },
  };
}

const longPage = (body: string) => `<html><body>${body}${"<p>שורה בקבלה של הסופר</p>".repeat(10)}</body></html>`;
const html = (body: string, status = 200) => new Response(body, { status, headers: { "content-type": "text/html; charset=utf-8" } });

describe("receipt link: fetching", () => {
  it("reads a page as text", async () => {
    const { fetch } = fake({ [LINK]: () => html(longPage("<td>חלב</td>")) });
    const r = await fetchReceiptLink(new URL(LINK), fetch);
    expect(r).toMatchObject({ kind: "text" });
    expect((r as { text: string }).text).toContain("חלב");
  });

  it("hands a PDF or a picture over as the file", async () => {
    const pdf = fake({ [LINK]: () => new Response(new Uint8Array([37, 80, 68, 70]), { headers: { "content-type": "application/pdf" } }) });
    expect(await fetchReceiptLink(new URL(LINK), pdf.fetch)).toEqual({ kind: "file", data: "JVBERg==", mimeType: "application/pdf" });
    const img = fake({ [LINK]: () => new Response(new Uint8Array([1, 2, 3]), { headers: { "content-type": "image/jpg" } }) });
    expect(await fetchReceiptLink(new URL(LINK), img.fetch)).toMatchObject({ kind: "file", mimeType: "image/jpeg" });
  });

  it("follows a redirect inside the allowed host", async () => {
    const target = "https://digi.rami-levy.co.il/receipt/42";
    const { fetch, calls } = fake({
      [LINK]: () => new Response(null, { status: 302, headers: { location: "/receipt/42" } }),
      [target]: () => html(longPage("<td>לחם</td>")),
    });
    expect(await fetchReceiptLink(new URL(LINK), fetch)).toMatchObject({ kind: "text" });
    expect(calls).toEqual([LINK, target]);
  });

  it("never follows a redirect to another address", async () => {
    const { fetch, calls } = fake({
      [LINK]: () => new Response(null, { status: 302, headers: { location: "http://169.254.169.254/latest/meta-data" } }),
    });
    expect(await fetchReceiptLink(new URL(LINK), fetch)).toBe("unreachable");
    expect(calls).toEqual([LINK]);
  });

  it("gives up on a redirect loop", async () => {
    const { fetch } = fake({ [LINK]: () => new Response(null, { status: 302, headers: { location: LINK } }) });
    expect(await fetchReceiptLink(new URL(LINK), fetch)).toBe("unreachable");
  });

  it("says why it could not read", async () => {
    expect(await fetchReceiptLink(new URL(LINK), fake({ [LINK]: () => html("", 404) }).fetch)).toBe("not-found");
    expect(await fetchReceiptLink(new URL(LINK), fake({ [LINK]: () => html("", 500) }).fetch)).toBe("unreachable");
    expect(await fetchReceiptLink(new URL(LINK), fake({ [LINK]: () => html("<div id=root></div><script src=app.js></script>") }).fetch)).toBe("empty-page");
    expect(await fetchReceiptLink(new URL(LINK), fake({ [LINK]: () => new Response("zip", { headers: { "content-type": "application/zip" } }) }).fetch)).toBe("unsupported");
    expect(await fetchReceiptLink(new URL(LINK), (async () => { throw new Error("timeout"); }) as FetchLike)).toBe("unreachable");
    const big = new Response(new Uint8Array(MAX_BYTES + 1), { headers: { "content-type": "application/pdf" } });
    expect(await fetchReceiptLink(new URL(LINK), fake({ [LINK]: () => big }).fetch)).toBe("too-large");
  });
});

// the shape of a Rami Levy web receipt (Nuxt): every figure in its own element, the agorot apart from the shekels
const RAMI_PAGE = `<html><body><div id="__nuxt"><div class="receipt">
<div>היי דנה,</div><div>הקבלה הדיגיטלית שלך</div>
<div><span>סניף גבעת שאול</span></div><div>סה"כ שולם</div><div><span>₪</span><span>1408</span><span>.27</span></div>
<div>85 פריטים</div>
<div class="item"><div>מבצע</div><div>מלפפון במלח 18-25 32</div><div>7290113192515</div>
<div><span>₪</span><span>15</span><span>.90</span> 2 יח' -₪<span>9</span><span>.10</span></div></div>
<div class="item"><div>בטטה</div><div>138</div><div><span>₪</span><span>3</span><span>.85</span> 0.652 ק"ג</div></div>
<div class="item"><div>שקיות ידני</div><div>5998</div><div><span>₪</span><span>2</span><span>.50</span></div><div>25</div><div>יח'</div></div>
<button>הצגת עוד 75 פריטים</button>
<div>סיכום התשלום</div><div>ישראכרט מגנטי **5522 ₪ 1408 .27</div><div>סה"כ כולל מע"מ ₪ 1408 .27</div>
<div>פרטי לקוח</div><div>שם מלא דנה כהן</div><div>טלפון 05****2055</div><div>אופן קבלה חשבונית בנייד</div>
<div>תודה שרכשת אצלנו!</div></div></div></body></html>`;

describe("receipt link: a Rami Levy page", () => {
  it("joins prices split into shekels and agorot", () => {
    const text = htmlToText(RAMI_PAGE);
    expect(text).toContain("₪ 15.90");
    expect(text).toContain("₪ 3.85");
    expect(text).toContain("₪ 1408.27");
    expect(text).not.toContain("15 .90"); // not left as a fragment
  });

  it("keeps what the model needs: the shop, the products with barcode, price and quantity, the count", () => {
    const text = redactReceiptText(htmlToText(RAMI_PAGE));
    expect(text).toContain("סניף גבעת שאול");
    expect(text).toContain("7290113192515");
    expect(text).toContain("0.652 ק\"ג");
    expect(text).toContain("85 פריטים");
    expect(text).toContain("הצגת עוד 75 פריטים");
  });

  it("does not hand the customer's details to the model", () => {
    const text = redactReceiptText(htmlToText(RAMI_PAGE));
    expect(text).not.toContain("דנה");
    expect(text).not.toContain("כהן");
    expect(text).not.toContain("05****2055");
    expect(text).not.toContain("5522");
    expect(text).not.toContain("פרטי לקוח");
    expect(text).toContain("סיכום התשלום"); // the totals stay
  });

  it("is fetched, cleaned and ready for the model", async () => {
    const { fetch } = fake({ [LINK]: () => html(RAMI_PAGE) });
    const r = (await fetchReceiptLink(new URL(LINK), fetch)) as { kind: string; text: string };
    expect(r.kind).toBe("text");
    expect(r.text).not.toContain("דנה");
    expect(r.text).toContain("מלפפון במלח");
  });
});

import sections from "./weatherTermsSections.json";
import initialSections from "./weatherTermsInitialSections.json";

export type WeatherTermsPage = { title: string; text?: string; html?: string };
const normalize = (value: string) => value.replace(/\s+/g, " ").trim();
const sectionText = (pages: typeof sections) => pages.map(section => section.title + "\n" + section.html
  .replace(/<\/(?:p|li|tr|h[1-6])>/gi, "\n").replace(/<[^>]+>/g, " ")
  .replace(/&nbsp;/g, " ").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")).join("\n\n");
const formattedDocuments = [sections, initialSections].map(pages => ({
  text: normalize(sectionText(pages)),
  pages: pages.map(page => ({ ...page, html: page.html
    .replace(/<table>/g, '<div class="weather-terms-table-wrap" role="region" aria-label="보험금 지급 기준표, 좌우로 스크롤" tabindex="0"><table>')
    .replace(/<\/table>/g, "</table></div>") })),
}));

// 서버 원문과 정확히 같은 본문에만 서식을 적용한다. 이전 계약의 본문은 바꾸지 않는다.
export function weatherTermsPages(terms: string): WeatherTermsPage[] {
  const document = formattedDocuments.find(candidate => candidate.text === normalize(terms));
  if (document) return document.pages;
  if (!terms.trim()) return [{ title: "상품 약관", text: "등록된 약관 내용이 없어요." }];
  const chapters = terms.split(/(?=^(?:제\d+장|별표\s*\d+[.]|먼저 읽는 핵심 안내))/m).filter(text => text.trim());
  return chapters.flatMap((chapter, chapterIndex) => {
    const title = chapter.match(/^(?:제\d+장|별표\s*\d+[.]|먼저 읽는 핵심 안내)[^\n]*/)?.[0] ?? (chapterIndex === 0 ? "상품 약관 안내" : "상품 약관");
    const pages: WeatherTermsPage[] = [];
    let rest = chapter;
    while (rest.length > 1800) {
      const newline = rest.lastIndexOf("\n", 1800);
      const boundary = newline > 900 ? newline + 1 : 1800;
      pages.push({ title, text: rest.slice(0, boundary) });
      rest = rest.slice(boundary);
    }
    if (rest) pages.push({ title, text: rest });
    return pages.map((page, index) => ({ ...page, title: pages.length > 1 ? `${title} (${index + 1}/${pages.length})` : title }));
  });
}

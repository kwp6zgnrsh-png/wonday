import sections from "./weatherTermsSections.json";

export type WeatherTermsPage = { title: string; text?: string; html?: string };
const normalize = (value: string) => value.replace(/\s+/g, " ").trim();
const draftText = sections.map(section => section.title + "\n" + section.html
  .replace(/<\/(?:p|li|tr|h[1-6])>/gi, "\n").replace(/<[^>]+>/g, " ")
  .replace(/&nbsp;/g, " ").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")).join("\n\n");

// 서버에 등록된 동일 약관은 장별 표 형식을 사용하고 작성자용 문서 안내는 제외한다.
export function weatherTermsPages(terms: string): WeatherTermsPage[] {
  if (normalize(terms) === normalize(draftText)) return sections.slice(1);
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

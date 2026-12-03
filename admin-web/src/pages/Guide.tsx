import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import source from "../content/model-maintenance-guide.md?raw";
import "./Guide.css";

type Block = { kind: "heading"; level: number; text: string } | { kind: "paragraph"; text: string } |
  { kind: "table"; rows: string[][] } | { kind: "list"; ordered: boolean; items: string[] } | { kind: "rule" };
const plain = (text: string) => text.replace(/\*\*/g, "");
function inline(text: string): ReactNode[] {
  return text.split(/(\*\*[^*]+\*\*|`[^`]+`|\[[^\]]+\]\(https?:\/\/[^\s)]+\))/g).filter(Boolean).map((part,index) => {
    if (part.startsWith("**")) return <strong key={index}>{part.slice(2,-2)}</strong>;
    if (part.startsWith("`")) return <code key={index}>{part.slice(1,-1)}</code>;
    const link = part.match(/^\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)$/);
    return link ? <a key={index} href={link[2]} target="_blank" rel="noreferrer">{link[1]}</a> : part;
  });
}
function blocksOf(text: string): Block[] {
  const lines = text.replace(/\r/g, "").split("\n"); const blocks: Block[] = [];
  let index = 0;
  while (index < lines.length) {
    const line = lines[index].trim();
    if (!line) { index++; continue; }
    const heading = line.match(/^(#{1,3})\s+(.+)$/);
    if (heading) { blocks.push({kind:"heading",level:heading[1].length,text:heading[2]}); index++; continue; }
    if (/^---+$/.test(line)) { blocks.push({kind:"rule"}); index++; continue; }
    if (line.startsWith("|")) {
      const rows: string[][] = [];
      while (index < lines.length && lines[index].trim().startsWith("|")) {
        const cells = lines[index++].trim().replace(/^\||\|$/g, "").split("|").map(cell=>cell.trim());
        if (!cells.every(cell=>/^:?-{3,}:?$/.test(cell))) rows.push(cells);
      }
      blocks.push({kind:"table",rows}); continue;
    }
    const list = line.match(/^(\d+\.|-)\s+(.+)$/);
    if (list) {
      const ordered = list[1] !== "-"; const items: string[] = [];
      while (index < lines.length) {
        const next = lines[index].trim().match(/^(\d+\.|-)\s+(.+)$/);
        if (!next || (next[1] !== "-") !== ordered) break;
        items.push(next[2]); index++;
      }
      blocks.push({kind:"list",ordered,items}); continue;
    }
    const paragraph = [line]; index++;
    while (index < lines.length && lines[index].trim() && !/^(#{1,3}\s|\||---+$|(?:\d+\.|-)\s)/.test(lines[index].trim())) paragraph.push(lines[index++].trim());
    blocks.push({kind:"paragraph",text:paragraph.join(" ")});
  }
  return blocks;
}
const parts = source.replace(/\r/g, "").split(/\n\s*\n/);
const title = parts[0]; const subtitle = parts[1]; const version = parts[2];
const blocks = blocksOf(parts.slice(3).join("\n\n"));
const contents = blocks.flatMap((block,index)=>block.kind === "heading" && block.level === 1 ? [{id:`guide-section-${index}`,title:plain(block.text)}] : []);

export function GuideContents({ active, onSelect }: { active: string; onSelect: (id: string) => void }) {
  const viewport = useRef<HTMLDivElement>(null);
  const destination = useRef<number | null>(null);
  const followed = useRef<string | null>(null);
  const followResize = useRef(false);

  const [edges, setEdges] = useState({ up: false, down: false });
  function refreshEdges() {
    const node = viewport.current;
    if (node) setEdges({up: node.scrollTop > 1, down: node.scrollTop + node.clientHeight < node.scrollHeight - 1});
  }
  useEffect(() => {
    const node = viewport.current;
    if (!node) return;
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(refreshEdges);
    observer?.observe(node); if (node.firstElementChild) observer?.observe(node.firstElementChild);
    window.addEventListener("resize", refreshEdges); refreshEdges();
    return () => { observer?.disconnect(); window.removeEventListener("resize", refreshEdges); };
  }, []);
  useLayoutEffect(() => {
    const node = viewport.current;
    if (!node || destination.current === null) return;
    // Arrow visibility can resize the viewport; apply the final edge after layout.
    node.scrollTo({top:destination.current < 0 ? 0 : node.scrollHeight,behavior:"instant"});
    destination.current = null;
  }, [edges.up,edges.down]);
  useLayoutEffect(() => {
    const changed = followed.current !== active;
    followed.current = active;
    if (!changed && !followResize.current) return;
    followResize.current = false;
    const node = viewport.current;
    const selected = node?.querySelector<HTMLElement>('[aria-current="location"]');
    if (!node || !selected || !node.clientHeight) return;
    const bounds = node.getBoundingClientRect(), item = selected.getBoundingClientRect();
    const delta = item.top < bounds.top ? item.top - bounds.top : item.bottom > bounds.bottom ? item.bottom - bounds.bottom : 0;
    if (delta) {
      node.scrollTo({top:node.scrollTop + delta,behavior:"instant"});
      // Only the active-section follow may trigger one correction after the top arrow resizes the viewport.
      followResize.current = changed && (node.scrollTop > 1) !== edges.up;
      refreshEdges();
    }
  }, [active, edges.up]);
  function arrow(direction: number, visible: boolean) {
    return <button type="button" className="guide-scroll-arrow" style={{visibility:visible ? "visible" : "hidden"}} aria-label={direction < 0 ? "목차 위로 이동" : "목차 아래로 이동"} aria-controls="guide-contents-list"
      onClick={()=>{const node = viewport.current; if (node) { followResize.current=false; destination.current=direction; node.scrollTo({top:direction < 0 ? 0 : node.scrollHeight,behavior:"instant"}); refreshEdges(); }}}>
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={direction < 0 ? "m6 15 6-6 6 6" : "m6 9 6 6 6-6"}/></svg>
    </button>;
  }
  return <section className="model-guide-contents" aria-label="가이드 목차">{arrow(-1,edges.up)}<div ref={viewport} className="guide-contents-viewport" onScroll={refreshEdges}><nav id="guide-contents-list">{contents.map(item => {
    const match = item.title.match(/^(\d+\.)\s+(.*)$/);
    const number = match?.[1] ?? "";
    const label = match?.[2] ?? item.title;
    const lines: Record<string, ReactNode> = {
      "0.": <>현재 구현과 가이드<br/>의 적용 범위</>,
      "1.": <>취소데이터와<br/>보험료</>,
      "4.": <>운영 감시와<br/>승인·복구 절차</>,
    };
    return <button key={item.id} type="button" className={active === item.id ? "selected" : ""} aria-label={item.title} aria-current={active === item.id ? "location" : undefined} onClick={()=>onSelect(item.id)}><span className="guide-menu-number">{number} </span><span className="guide-menu-title">{lines[number] ?? label}</span></button>;
  })}</nav></div>{arrow(1,edges.down)}</section>;
}

export default function Guide({ onTop, onSectionChange }: { onTop: () => void; onSectionChange: (id: string) => void }) {
  useEffect(() => {
    let target: string | null = null;
    function navigate(event: Event) { target = (event as CustomEvent<string>).detail; }
    function cancel(event: Event) {
      if (event.target instanceof Element && event.target.closest(".model-guide-contents")) return;
      if (event instanceof window.KeyboardEvent && !["ArrowUp","ArrowDown","PageUp","PageDown","Home","End"," ","Escape"].includes(event.key)) return;
      target = null; updateSection();
    }
    function finish(event: Event) { if (event.target instanceof Element && event.target.closest(".model-guide-contents")) return; target = null; updateSection(); }
    function updateSection(event?: Event) {
      const article = document.querySelector<HTMLElement>(".model-guide-document");
      if (!article) return;
      if (event?.type === "scroll" && event.target instanceof Element && !event.target.contains(article)) return;
      let container = article.parentElement;
      while (container && !/(auto|scroll)/.test(getComputedStyle(container).overflowY)) container = container.parentElement;
      const bottom = container ? container.getBoundingClientRect().bottom : window.innerHeight;
      const bounds = article.getBoundingClientRect();
      let current = "guide-intro";
      for (const item of contents) {
        const heading = document.getElementById(item.id);
        if (heading && heading.getBoundingClientRect().top <= 96) current = item.id;
      }
      // A short last section cannot always reach the heading threshold before scrolling stops.
      if (bounds.top < 0 && bounds.bottom <= bottom + 1) current = contents[contents.length - 1].id;
      if (target) {
        if (current !== target) return;
        target = null;
      }
      onSectionChange(current);
    }
    // Capture also covers a scrollable content container without scrolling the sidebar itself.
    window.addEventListener("scroll", updateSection, {capture:true, passive:true});
    window.addEventListener("resize", updateSection);
    window.addEventListener("guide:navigate", navigate);
    window.addEventListener("scrollend", finish);
    window.addEventListener("wheel", cancel, {passive:true});
    window.addEventListener("touchstart", cancel, {passive:true});
    window.addEventListener("pointerdown", cancel);
    window.addEventListener("keydown", cancel);
    updateSection();
    return () => {
      window.removeEventListener("scroll", updateSection, true); window.removeEventListener("resize", updateSection);
      window.removeEventListener("guide:navigate", navigate); window.removeEventListener("scrollend", finish);
      window.removeEventListener("wheel", cancel); window.removeEventListener("touchstart", cancel);
      window.removeEventListener("pointerdown", cancel); window.removeEventListener("keydown", cancel);
    };
  }, [onSectionChange]);
  return <div className="model-guide-layout">
    <article className="model-guide-document" aria-label={title}>
      <header id="guide-intro" tabIndex={-1}><span className="model-guide-eyebrow">MODEL OPERATIONS</span><h2>{title}</h2><p className="model-guide-subtitle">{subtitle}</p><span className="model-guide-version">{version}</span></header>
      <div className="model-guide-body">{blocks.map((block,index)=> {
        if (block.kind === "heading") { const Heading = block.level === 1 ? "h3" : "h4"; return <Heading key={index} id={`guide-section-${index}`} tabIndex={-1}>{inline(block.text)}</Heading>; }
        if (block.kind === "paragraph") return <p key={index}>{inline(block.text)}</p>;
        if (block.kind === "rule") return <hr key={index}/>;
        if (block.kind === "table") return <div key={index} className="model-guide-table" role="region" aria-label={plain(block.rows[0]?.join(" · ") ?? "안내 표")} tabIndex={0}><table><thead><tr>{block.rows[0]?.map((cell,i)=><th key={i} scope="col">{inline(cell)}</th>)}</tr></thead><tbody>{block.rows.slice(1).map((row,i)=><tr key={i}>{row.map((cell,j)=><td key={j}>{inline(cell)}</td>)}</tr>)}</tbody></table></div>;
        const List = block.ordered ? "ol" : "ul";
        return <List key={index}>{block.items.map((item,i)=><li key={i}>{inline(item)}</li>)}</List>;
      })}</div>
      <button type="button" className="model-guide-top" onClick={onTop}>맨 위로 ↑</button>
    </article>
  </div>;
}

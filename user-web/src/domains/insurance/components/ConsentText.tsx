// Preserve the document wording; only normalize section-label spacing for display.
function formatConsentHeading(line:string){return line.replace(/^(\d+[.)])\s*/, '$1 ').replace(/^(제\s*\d+\s*[장조])\s*/, '$1 ').trim()}
export default function ConsentText({text}:{text:string}){
 return <article className="consent-plain-document">{text.split(/\r?\n/).map((line,index)=>{
  if(!line.trim())return null
  const heading=/^\s*(?:\d+[.)]\s*|제\s*\d+\s*[장조]|목\s*차\s*$|\[[^\]]+\]\s*$)/.test(line)
  return heading?<h3 key={index}>{formatConsentHeading(line.trim())}</h3>:<p key={index}>{line}</p>
 })}</article>
}

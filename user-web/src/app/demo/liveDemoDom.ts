// WON뱅킹 mounts its existing UI in an open shadow root.
export function demoFrameReady(doc:Document|null|undefined,session:number):doc is Document {
  return !!doc&&new URL(doc.URL).searchParams.get("run")===String(session)&&doc.documentElement.dataset.autoDemoFrame==="true"&&doc.documentElement.dataset.autoDemoReady==="true";
}
export function queryDemoElements(root:Document|ShadowRoot|Element,selector:string):HTMLElement[] {
  const found=[...root.querySelectorAll<HTMLElement>(selector)];
  for(const element of root.querySelectorAll("*"))if(element.shadowRoot)found.push(...queryDemoElements(element.shadowRoot,selector));
  return found;
}

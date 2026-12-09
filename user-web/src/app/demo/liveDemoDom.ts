// WON뱅킹 mounts its existing UI in an open shadow root.
export type DemoDestination="home"|"farm"|"insurance"|"banking"|"global";
export function isDemoDestination(value:unknown):value is DemoDestination {
  return typeof value==="string"&&["home","farm","insurance","banking","global"].includes(value);
}
export function demoFrameReady(doc:Document|null|undefined,session:number):doc is Document {
  return !!doc&&new URL(doc.URL).searchParams.get("run")===String(session)&&doc.documentElement.dataset.autoDemoFrame==="true"&&doc.documentElement.dataset.autoDemoReady==="true";
}
export function queryDemoElements(root:Document|ShadowRoot|Element,selector:string):HTMLElement[] {
  const found=[...root.querySelectorAll<HTMLElement>(selector)];
  for(const element of root.querySelectorAll("*"))if(element.shadowRoot)found.push(...queryDemoElements(element.shadowRoot,selector));
  return found;
}

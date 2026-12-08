// WON뱅킹 mounts its existing UI in an open shadow root.
export function queryDemoElements(root:Document|ShadowRoot|Element,selector:string):HTMLElement[] {
  const found=[...root.querySelectorAll<HTMLElement>(selector)];
  for(const element of root.querySelectorAll("*"))if(element.shadowRoot)found.push(...queryDemoElements(element.shadowRoot,selector));
  return found;
}

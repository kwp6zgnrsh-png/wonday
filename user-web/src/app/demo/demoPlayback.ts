/** Pause the clock without cancelling or repeating the current UI action. */
export async function playbackDelay(ms:number,signal:AbortSignal,state:()=>{running:boolean;speed:number}) {
  let remaining=ms;
  while(remaining>0){
    if(signal.aborted)throw new DOMException("Aborted","AbortError");
    const current=state();
    const slice=Math.min(25,remaining/Math.max(current.speed,.01));
    await new Promise<void>((resolve,reject)=>{
      const abort=()=>{clearTimeout(timer);reject(new DOMException("Aborted","AbortError"));};
      const timer=setTimeout(()=>{signal.removeEventListener("abort",abort);resolve();},slice);
      signal.addEventListener("abort",abort,{once:true});
    });
    if(current.running&&state().running)remaining-=slice*current.speed;
  }
  while(!state().running){
    if(signal.aborted)throw new DOMException("Aborted","AbortError");
    await new Promise(resolve=>setTimeout(resolve,25));
  }
}

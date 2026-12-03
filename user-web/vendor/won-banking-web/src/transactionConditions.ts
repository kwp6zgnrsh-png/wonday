export type Conditions={period:string;kind:string;oldest:boolean;min:string;max:string;start:string;end:string}
export const initialConditions:Conditions={period:'3',kind:'all',oldest:false,min:'',max:'',start:'2026-09-03',end:'2026-12-03'}
export function conditionDates(c:Conditions){return c.period==='custom'?[c.start,c.end]:[c.period==='month'?'2026-12-01':c.period==='12'?'2025-12-03':c.period==='6'?'2026-06-03':'2026-09-03','2026-12-03']}

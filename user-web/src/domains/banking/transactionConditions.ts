export type Conditions = { period: string; kind: string; oldest: boolean; min: string; max: string; start: string; end: string };
export function koreanDate(date = new Date()): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).format(date);
}
export function createInitialConditions(): Conditions {
  return { period: '3', kind: 'all', oldest: false, min: '', max: '', start: '', end: '' };
}
export function conditionDates(conditions: Conditions, today = koreanDate()): [string, string] {
  if (conditions.period === 'custom') return [conditions.start, conditions.end];
  if (conditions.period === 'month') return [today.slice(0, 7) + '-01', today];
  const [year, month, day] = today.split('-').map(Number);
  const months = ['3', '6', '12'].includes(conditions.period) ? Number(conditions.period) : 3;
  const first = new Date(Date.UTC(year, month - 1 - months, 1));
  const lastDay = new Date(Date.UTC(first.getUTCFullYear(), first.getUTCMonth() + 1, 0)).getUTCDate();
  first.setUTCDate(Math.min(day, lastDay));
  return [first.toISOString().slice(0, 10), today];
}

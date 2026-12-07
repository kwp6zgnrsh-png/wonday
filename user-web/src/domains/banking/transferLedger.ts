const salaryEntries=[
 {id:'salary-1',date:'2026.11.26',time:'17:10',sender:'이온농장',enSender:'Lee On Farm',job:'사과 수확',enJob:'Apple harvesting',amount:120000,account:'1002-•••-••1899'},
 {id:'salary-2',date:'2026.11.25',time:'17:05',sender:'진위 딸기농장',enSender:'Jinwi Strawberry Farm',job:'딸기 수확',enJob:'Strawberry harvesting',amount:110000,account:'1002-•••-••1899'},
 {id:'salary-3',date:'2026.11.23',time:'17:20',sender:'이온농장',enSender:'Lee On Farm',job:'사과 선별',enJob:'Apple sorting',amount:120000,account:'1002-•••-••1899'},
]

// Build balances in chronological order before any presentation filters.
const openingBalance=1899
let balance=openingBalance
export const entries=[...salaryEntries].reverse().map(entry=>({...entry,balance:(balance+=entry.amount)})).reverse()
export const currentBalance=balance

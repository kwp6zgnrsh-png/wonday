import type { ReactNode } from "react";

const won = <path d="m7.5 9 2 6 2.5-6 2.5 6 2-6M7 11.5h10" fill="none" stroke="#fff" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" />;
const certificate = <><rect x="3" y="2" width="16" height="19" rx="3" fill="#4ec9df" /><path d="M6 6h9M6 9h4" stroke="#b5edf6" strokeWidth="1.6" strokeLinecap="round" /><path d="M14 16h6v7l-3-1.6-3 1.6Z" fill="#138eaa" /><circle cx="17" cy="16" r="4.2" fill="#138eaa" /><path d="m17 13.5.8 1.5 1.7.3-1.2 1.2.2 1.7-1.5-.8-1.5.8.3-1.7-1.3-1.2 1.7-.3Z" fill="#fff" /></>;
const icons: Record<string, ReactNode> = {
  check: <><path d="M12 1.5c1.7 0 2.1 1.7 3.5 2.1 1.5.4 2.8-.4 3.9.7 1.1 1.1.3 2.4.7 3.9.4 1.4 2.1 1.8 2.1 3.5s-1.7 2.1-2.1 3.5c-.4 1.5.4 2.8-.7 3.9-1.1 1.1-2.4.3-3.9.7-1.4.4-1.8 2.1-3.5 2.1s-2.1-1.7-3.5-2.1c-1.5-.4-2.8.4-3.9-.7-1.1-1.1-.3-2.4-.7-3.9-.4-1.4-2.1-1.8-2.1-3.5S3.5 9.6 3.9 8.2c.4-1.5-.4-2.8.7-3.9 1.1-1.1 2.4-.3 3.9-.7 1.4-.4 1.8-2.1 3.5-2.1Z" fill="#12ae8c" /><path d="m7.5 12 3 3 6-6" fill="none" stroke="#fff" strokeWidth="2.1" strokeLinecap="round" strokeLinejoin="round" /></>,
  transfer: <><circle cx="12" cy="12" r="10.5" fill="#278cf8" />{won}</>,
  account: <><path d="M4 5h17l2 13.5a2 2 0 0 1-2 2H5Z" fill="#1664c8" /><path d="M2.5 5H21l-2 13.4a2.3 2.3 0 0 1-2.3 2.1H3a2.2 2.2 0 0 1-2.2-2.6Z" fill="#74adff" /><path d="M2.5 5H21l-.5 3H2Z" fill="#4094fb" /><path d="M5 17h3" stroke="#fff" strokeWidth="1.7" strokeLinecap="round" /></>,
  globe: <><circle cx="12" cy="12" r="10.5" fill="#4bc9df" /><path d="M3.5 5.8A10.5 10.5 0 0 1 16.7 2.6c-.8 2.1-1.8 3.8-4.1 4-2 .2-3.2-.2-3.1 2.4.1 2-1.9 3.2-4.1 2.5C2.6 10.8 2.9 8 3.5 5.8ZM11.8 17.5c1.6-1.5 5.4.3 9.6-1.2a10.5 10.5 0 0 1-9.4 6.2c-1.7-.5-1.8-3.5-.2-5Z" fill="#0d9d84" /></>,
  bill: <><path d="M4 4h16v17l-2-1-2 1-2-1-2 1-2-1-2 1-2-1-2 1Z" fill="#a99bfa" /><path d="M4 3h16" stroke="#7e6add" strokeWidth="3" strokeLinecap="round" />{won}</>,
  product: <><rect x="1.5" y="4" width="21" height="17" rx="2.4" fill="#2788ff" /><path d="M1.5 7V5.5A1.5 1.5 0 0 1 3 4h18a1.5 1.5 0 0 1 1.5 1.5V7Z" fill="#79afff" />{won}</>,
  card: <><rect x="4" y="1.5" width="17" height="21" rx="2.5" fill="#97a5ff" /><path d="M17 1.5h2a2 2 0 0 1 2 2v17a2 2 0 0 1-2 2h-2Z" fill="#7c91fa" /><rect x="7" y="4" width="3.2" height="5" rx="1" fill="#fff" /></>,
  gift: <><rect x="3.5" y="9" width="17" height="13" rx="1.3" fill="#ff9acb" /><rect x="1.5" y="5.5" width="21" height="5.5" rx="1.5" fill="#f84f9d" /><path d="M12 7v15" stroke="#f84f9d" strokeWidth="3.7" /><path d="M11.8 6C4 7 4 .4 7.7 1.5c2 .6 3.4 3 4.1 4.5Zm.4 0C20 7 20 .4 16.3 1.5c-2 .6-3.4 3-4.1 4.5Z" fill="none" stroke="#f84f9d" strokeWidth="1.8" /></>,
  heart: <><path d="M12 17C6 13 2.4 9.1 3 5.4 3.7.5 9.5 0 12 4c2.5-4 8.3-3.5 9 1.4.6 3.7-3 7.6-9 11.6Z" fill="#ff6047" /><path d="M1 17.3h5l4-2.1c2-.7 3.6.6 2.8 2l-3.2 1.1h5.1l6.5-3c2-.8 3.6 1.6 1.5 2.7l-7.2 4H8.4L4 21H1Z" fill="#ffc365" /></>,
  document: certificate,
  bank: <><path d="m2 8 10-6 10 6v3H2Z" fill="#84adff" /><path d="M4 11h3v9H4Zm7 0h3v9h-3Zm7 0h3v9h-3Z" fill="#b6ccfa" /><path d="M2 19h20v3H2Z" fill="#86aeff" /><circle cx="19" cy="19" r="4.8" fill="#4c6680" /><g transform="translate(13 13) scale(.5)">{won}</g></>,
  support: <><rect x="2" y="5" width="20" height="17" rx="3" fill="#7d92ad" /><rect x="5" y="2" width="14" height="15" rx="2" fill="#dedfe0" /><path d="M8 6h7M8 9h5" stroke="#a8adb2" strokeWidth="1.6" strokeLinecap="round" /><path d="M2 13h7l3 3h10v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2Z" fill="#7d92ad" /></>,
  help: <><rect x="8" y="8" width="14" height="14" rx="3" fill="#c1b6ff" /><rect x="1" y="1" width="16" height="16" rx="3.5" fill="#7859ed" /><path d="M6.4 6.2a2.4 2.4 0 1 1 4.2 1.5L9 9.2v1" fill="none" stroke="#fff" strokeWidth="1.7" strokeLinecap="round" /><circle cx="9" cy="13" r=".9" fill="#fff" /></>,
};

export default function BankCategoryIcon({ kind }: { kind: string }) {
  return <svg className="bank-category-icon" data-category-icon={kind} viewBox="0 0 24 24" fill="none" aria-hidden="true">{icons[kind] ?? icons.support}</svg>;
}
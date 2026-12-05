export default function GlobalPermissionIcon({ kind }: { kind: string }) {
  return <svg viewBox="0 0 48 48" fill="none" stroke="#182027" strokeWidth="2.1" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {kind === "camera" ? <>
      <path d="M9 14h5l4-6h12l4 6h5a5 5 0 0 1 5 5v18a5 5 0 0 1-5 5H9a5 5 0 0 1-5-5V19a5 5 0 0 1 5-5Z" />
      <circle cx="24" cy="27" r="7" stroke="#39a8ff" strokeWidth="4" />
      <circle cx="36" cy="20" r="1.8" fill="#8bd0ff" stroke="none" />
    </> : kind === "photo" ? <>
      <rect x="6" y="6" width="36" height="31" rx="5" />
      <path d="m11 31 9-10 8 7 4-4 6 7Z" fill="#39a8ff" stroke="none" />
      <circle cx="31" cy="16" r="2.6" fill="#8bd0ff" stroke="none" />
      <path d="M13 42h22" />
    </> : <>
      <path d="M11 43h26" stroke="#8bcaff" />
      <path d="M24 43S9 29 9 21a15 15 0 0 1 30 0c0 8-15 22-15 22Z" />
      <circle cx="24" cy="21" r="6" fill="#39a8ff" stroke="none" />
    </>}
  </svg>;
}
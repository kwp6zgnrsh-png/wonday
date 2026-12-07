export default function IdentityDocumentPreview({ name, documentType = '주민등록증', number = '••••••-•••••••' }: {
  name: string; documentType?: string; number?: string;
}) {
  return <div className="camera-demo bank-identity-preview">
    <span className="camera-tag">신분증 확인</span>
    <div className="sample-id">
      <span>{documentType}</span>
      <div className="sample-id-body">
        <svg width="48" height="48" viewBox="0 0 48 48" fill="none" aria-hidden="true">
          <circle cx="24" cy="15" r="8" fill="#83b7ed"/><path d="M8 43c0-18 32-18 32 0" fill="#83b7ed"/>
        </svg>
        <div><strong>{name}</strong><p>{number}</p><i/><i/></div>
      </div>
    </div>
    {['tl', 'tr', 'bl', 'br'].map(corner => <span key={corner} className={`camera-corner ${corner}`}/>)}
  </div>;
}

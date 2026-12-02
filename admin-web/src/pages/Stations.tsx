import { useState } from "react";
import { Empty, Search } from "../components/ui";
import type { WeatherStation } from "../api/adminWeatherApi";

export default function Stations({ catalog = [] }: { catalog?: WeatherStation[] }) {
  const stations = catalog.map(row => ({ code: row.stationCode, name: row.name, address: row.address ?? "미등록", latitude: row.latitude, longitude: row.longitude }));
  const [query,setQuery] = useState("");
  const [sort,setSort] = useState("name");
  const filtered=stations.filter(station=>(station.code+" "+station.name+" "+station.address).includes(query.trim())).sort((a,b)=>sort==="code"?a.code.localeCompare(b.code):a.name.localeCompare(b.name,"ko"));
  return <section className="panel contract-sheet station-sheet">
    <div className="table-toolbar"><Search label="관측소 검색" value={query} onChange={setQuery} placeholder="관측소 이름, 코드, 주소 검색"/><label className="select-field"><span className="sr-only">관측소 정렬</span><select value={sort} onChange={event=>setSort(event.target.value)}><option value="name">관측소 이름순</option><option value="code">관측소 코드순</option></select></label><span className="result-count">{filtered.length} / {stations.length}개</span></div>
    <div className="contract-sheet-scroll"><table><thead><tr><th>관측소 코드</th><th>관측소 이름</th><th>주소</th><th>위도</th><th>경도</th><th>제공 기관</th></tr></thead><tbody>{filtered.map(station=><tr key={station.code}><td className="mono">{station.code}</td><td><strong>{station.name}</strong></td><td>{station.address}</td><td>{station.latitude?.toFixed(6) ?? "미확보"}</td><td>{station.longitude?.toFixed(6) ?? "미확보"}</td><td>농촌진흥청 · RDA</td></tr>)}</tbody></table>{!filtered.length && <Empty title="검색 결과가 없어요" action={<button className="secondary" onClick={()=>setQuery("")}>검색 초기화</button>}/>}</div>
  </section>;
}

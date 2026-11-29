import { useState } from "react";
import Icon from "../components/Icon";
import {
  Badge,
  Notice,
  Empty,
  Search,
  SectionHead,
  DetailHeader,
  Facts,
} from "../components/ui";
import { stations } from "../demo/stations";
import type { Station } from "../demo/types";

export default function Stations() {
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<Station | null>(null);
  const filtered = stations.filter((station) =>
    `${station.code} ${station.name} ${station.address}`.includes(query.trim()),
  );
  return (
    <>
      <div className="catalog-banner">
        <span className="catalog-icon">
          <Icon name="pin" size={28} />
        </span>
        <div>
          <span className="eyebrow">GYEONGGI STATION CATALOG</span>
          <h2>경기 24개 관측소</h2>
          <p>
            프로젝트에서 사용하는 고정 기준정보입니다. 수정·동기화 기능은
            제공하지 않습니다.
          </p>
        </div>
        <Badge tone="green">RDA · 고정 카탈로그</Badge>
      </div>
      <div className={`split-layout ${selected ? "with-detail" : ""}`}>
        <section className="panel list-panel">
          <SectionHead
            title="관측소 기준정보"
            description="코드·이름·좌표는 기존 보험 DB 초기 자료를 사용합니다."
          />
          <div className="table-toolbar">
            <Search
              value={query}
              onChange={setQuery}
              label="관측소 검색"
              placeholder="관측소 이름, 코드, 주소 검색"
            />
            <span className="result-count">
              {filtered.length} / {stations.length}개
            </span>
          </div>
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>관측소</th>
                  <th>주소</th>
                  <th>위도</th>
                  <th>경도</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((station) => (
                  <tr
                    key={station.code}
                    className={
                      selected?.code === station.code ? "selected-row" : ""
                    }
                  >
                    <td>
                      <button
                        className="table-link"
                        onClick={() => setSelected(station)}
                      >
                        <strong>
                          {station.name} <Icon name="chevron" size={13} />
                        </strong>
                        <small className="mono">{station.code}</small>
                      </button>
                    </td>
                    <td className="address-cell">{station.address}</td>
                    <td className="mono">{station.latitude.toFixed(6)}</td>
                    <td className="mono">{station.longitude.toFixed(6)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {filtered.length === 0 && (
            <Empty
              action={
                <button className="secondary" onClick={() => setQuery("")}>
                  검색 초기화
                </button>
              }
            />
          )}
        </section>
        {selected && (
          <aside className="panel detail-panel" key={selected.code}>
            <DetailHeader
              eyebrow="STATION INFORMATION"
              title={selected.name}
              onClose={() => setSelected(null)}
            />
            <div className="detail-content">
              <Badge tone="green">고정 기준정보</Badge>
              <div className="station-coordinate-art" aria-hidden="true">
                <div />
                <span>
                  <Icon name="pin" size={35} />
                </span>
                <i />
              </div>
              <Facts
                items={[
                  ["관측소 코드", <code>{selected.code}</code>],
                  ["제공 기관", "농촌진흥청 · RDA"],
                  ["주소", selected.address],
                  ["위도", selected.latitude.toFixed(6)],
                  ["경도", selected.longitude.toFixed(6)],
                ]}
              />
              <Notice>
                작업지 좌표와 가장 가까운 관측소를 보험 서버에서 선정합니다.
                관측소 선정 자체는 위험 판정이 아닙니다.
              </Notice>
              <p className="helper-text">
                접수별로 선정된 관측소는 접수 상세에서 확인할 수 있어요.
              </p>
            </div>
          </aside>
        )}
      </div>
    </>
  );
}

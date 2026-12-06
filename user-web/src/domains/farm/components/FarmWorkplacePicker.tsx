import { useEffect, useMemo, useRef, useState } from "react";
import { loadKakaoMaps } from "../model/farmKakaoMap";
import { isGyeonggiPin } from "../model/farmMapLocation";
import type { KakaoAddress, KakaoMap, KakaoMarker, KakaoMaps, MapPoint } from "../model/farmKakaoMap";

type Selection = { owner: object; address: string; latitude: number; longitude: number; confirmed: boolean };
export default function FarmWorkplacePicker({ address, disabled, compact = false }: { address: string; disabled: boolean; compact?: boolean }) {
  const owner = useMemo(() => ({ address }), [address]);
  const container = useRef<HTMLDivElement>(null);
  const instance = useRef<{ maps: KakaoMaps; map: KakaoMap; marker: KakaoMarker } | null>(null);
  const sequence = useRef(0), hidden = useRef(false), locked = useRef(disabled), markerActive = useRef(false);
  const [maps, setMaps] = useState<KakaoMaps | null>(null);
  const [selection, setSelection] = useState<Selection | null>(null);
  const [results, setResults] = useState<{ owner: object; rows: KakaoAddress[] } | null>(null);
  const [searching, setSearching] = useState<{ owner: object; id: number } | null>(null);
  const cancelSearch = useRef<(() => void) | null>(null);
  const busy = searching?.owner === owner;
  const [error, setError] = useState("");
  const selected = selection?.owner === owner ? selection : null;
  useEffect(() => { locked.current = disabled; instance.current?.marker.setDraggable(!disabled); }, [disabled]);
  useEffect(() => {
    const invalidate = () => { ++sequence.current; };
    invalidate();
    const hide = () => { hidden.current = true; invalidate(); cancelSearch.current?.(); cancelSearch.current = null; setSearching(null); };
    const show = () => { hidden.current = false; setSearching(null); };
    window.addEventListener("pagehide", hide); window.addEventListener("pageshow", show);
    return () => { invalidate(); cancelSearch.current?.(); cancelSearch.current = null; window.removeEventListener("pagehide", hide); window.removeEventListener("pageshow", show); };
  }, [owner]);
  useEffect(() => {
    if (!maps || !container.current) return;
    const center = new maps.LatLng(37.2794, 127.0176);
    const map = new maps.Map(container.current, { center, level: 4 });
    const marker = new maps.Marker({ map, position: center, draggable: !locked.current });
    marker.setMap(null);
    const pick = (point: MapPoint) => {
      if (locked.current || hidden.current) return;
      const latitude = point.getLat(), longitude = point.getLng();
      if (!isGyeonggiPin({latitude,longitude})) { marker.setMap(null); setSelection(null); setError("경기도 작업장 지도 허용 범위를 벗어났어요. 범위 안의 위치를 다시 선택해 주세요."); return; }
      marker.setPosition(point); marker.setMap(map);
      setSelection({ owner, address, latitude: Number(latitude.toFixed(7)), longitude: Number(longitude.toFixed(7)), confirmed: false });
      setError("");
    };
    const click = (event?: { latLng?: MapPoint }) => { if (event?.latLng) pick(event.latLng); };
    const drag = () => pick(marker.getPosition());
    // 검색 결과를 고르기 전에는 지도 클릭만으로 주소와 무관한 핀을 확정하지 않는다.
    const clickAfterSearch = (event?: { latLng?: MapPoint }) => { if (markerActive.current) click(event); };
    const dragAfterSearch = () => { if (markerActive.current) drag(); };
    markerActive.current = false;
    maps.event.addListener(map, "click", clickAfterSearch); maps.event.addListener(marker, "dragend", dragAfterSearch);
    instance.current = { maps, map, marker };
    const resize = typeof ResizeObserver === "function" ? new ResizeObserver(() => map.relayout()) : null;
    if (resize) resize.observe(container.current);
    const element = container.current;
    return () => { resize?.disconnect(); maps.event.removeListener(map, "click", clickAfterSearch); maps.event.removeListener(marker, "dragend", dragAfterSearch); marker.setMap(null); instance.current = null; element.replaceChildren(); };
  }, [maps, owner, address]);
  function choose(row: KakaoAddress) {
    const current = instance.current;
    if (!current || disabled || hidden.current) return;
    const latitude = Number(row.y), longitude = Number(row.x);
    if (!/^-?\d+(?:\.\d+)?$/.test(row.x) || !/^-?\d+(?:\.\d+)?$/.test(row.y) || !isGyeonggiPin({latitude,longitude})) { setSelection(null); current.marker.setMap(null); setError("검색된 좌표를 확인하지 못했어요. 경기도 작업장 지도 허용 범위 안의 주소를 다시 선택해 주세요."); return; }
    const point = new current.maps.LatLng(latitude, longitude);
    current.marker.setPosition(point); current.marker.setMap(current.map); current.map.setCenter(point); markerActive.current = true;
    setSelection({ owner, address, latitude: Number(latitude.toFixed(7)), longitude: Number(longitude.toFixed(7)), confirmed: false });
    setError("");
  }
  async function search() {
    if (disabled || hidden.current) return;
    if (!address.trim()) { setError("작업지 주소를 먼저 입력해 주세요."); return; }
    cancelSearch.current?.(); cancelSearch.current = null;
    const id = ++sequence.current;
    setSearching({ owner, id }); setError(""); setSelection(null); setResults(null);
    markerActive.current = false; instance.current?.marker.setMap(null);
    let timer: ReturnType<typeof setTimeout> | undefined;
    let cancel: (() => void) | undefined;
    try {
      const sdk = await loadKakaoMaps();
      if (id !== sequence.current || hidden.current) return;
      setMaps(sdk);
      const rows = await new Promise<KakaoAddress[]>((resolve, reject) => {
        cancel = () => { if (timer) globalThis.clearTimeout(timer); reject(new Error("이전 주소 검색을 중단했어요.")); };
        cancelSearch.current = cancel;
        timer = globalThis.setTimeout(() => reject(new Error("주소 검색 시간이 초과됐어요. 다시 검색해 주세요.")), 15000);
        new sdk.services.Geocoder().addressSearch(address, (value, status) => {
          if (status === sdk.services.Status.OK && Array.isArray(value)) resolve(value.filter(x => x && typeof x.address_name === "string" && x.address_name.trim() && typeof x.x === "string" && typeof x.y === "string"));
          else if (status === sdk.services.Status.ZERO_RESULT) resolve([]);
          else reject(new Error("주소 검색에 실패했어요. 주소와 연결 상태를 확인해 주세요."));
        }, { size: 30, page: 1 });
      });
      if (id !== sequence.current || hidden.current) return;
      setResults({ owner, rows });
      if (!rows.length) setError("검색 결과가 없어요. 도로명 주소나 지번을 더 자세히 입력해 주세요.");
    } catch (problem) {
      if (id === sequence.current && !hidden.current) setError(problem instanceof Error ? problem.message : "주소를 검색하지 못했어요.");
    } finally { if (timer) globalThis.clearTimeout(timer); if (cancelSearch.current === cancel) cancelSearch.current = null; if (id === sequence.current) setSearching(null); }
  }
  return <section className={compact ? "farm-workplace-picker farm-workplace-picker-compact" : "farm-workplace-picker"} aria-label="작업장 위치 선택">
    {!compact && <h3>작업장 지도 위치</h3>}
    {!compact && <p className="fine">주소를 검색한 뒤 결과를 선택하세요. 지도 클릭이나 핀 이동으로 위치를 조정하고 확정하면 좌표가 자동 저장돼요.</p>}
    <button type="button" className="secondary" disabled={disabled} onClick={() => { void search(); }}>{busy ? "주소 다시 검색" : "작업지 주소 검색"}</button>
    {busy && <p role="status">주소를 검색하고 있어요.</p>}
    {error && <p className="farm-auth-error" role="alert">{error}</p>}
    {results?.owner === owner && results.rows.length > 0 && <div className="farm-location-results" aria-label="주소 검색 결과">{results.rows.map((row, index) =>
      <button type="button" className="secondary" key={row.address_name + index} disabled={disabled || busy} onClick={() => choose(row)}>{row.address_name}</button>)}
      <p className="fine">검색 결과는 최대 30곳이에요. 원하는 주소가 없으면 번지까지 입력해 다시 검색하세요.</p></div>}
    <div ref={container} className="farm-location-map" aria-label="작업장 핀 조정 지도" hidden={!maps} />
    {selected && <><p className="fine">선택 좌표: {selected.latitude}, {selected.longitude}</p>
      <button type="button" className="secondary" disabled={disabled || selected.confirmed} onClick={() => setSelection({ ...selected, confirmed: true })}>{selected.confirmed ? "작업장 위치 확정됨" : "이 위치로 확정"}</button></>}
    {!compact && <p className="fine" role="status">{selected?.confirmed ? "확정한 작업장 좌표를 등록에 사용해요." : "작업장 위치를 확정해 주세요. 주소를 바꾸면 다시 검색·확정해야 해요."}</p>}
    <input type="hidden" name="pinAddress" value={selected?.address ?? ""} />
    <input type="hidden" name="latitude" value={selected?.latitude ?? ""} />
    <input type="hidden" name="longitude" value={selected?.longitude ?? ""} />
    <input type="hidden" name="pinConfirmed" value={selected?.confirmed ? "yes" : ""} />
  </section>;
}

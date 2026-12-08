export type MapPoint = { getLat(): number; getLng(): number };
export type KakaoMap = { setCenter(point: MapPoint): void; relayout(): void };
export type KakaoMarker = { getPosition(): MapPoint; setPosition(point: MapPoint): void; setMap(map: KakaoMap | null): void; setDraggable(value: boolean): void };
export type KakaoAddress = Readonly<{ address_name: string; x: string; y: string }>;
export type KakaoMaps = {
  load(callback: () => void): void;
  LatLng: new (latitude: number, longitude: number) => MapPoint;
  Map: new (container: HTMLElement, options: { center: MapPoint; level: number }) => KakaoMap;
  Marker: new (options: { map: KakaoMap; position: MapPoint; draggable: boolean }) => KakaoMarker;
  event: { addListener(target: object, event: string, handler: (event?: { latLng?: MapPoint }) => void): void;
    removeListener(target: object, event: string, handler: (event?: { latLng?: MapPoint }) => void): void };
  services: { Status: { OK: string; ZERO_RESULT: string }; Geocoder: new () => {
    addressSearch(address: string, callback: (result: KakaoAddress[], status: string) => void, options?: { size: number; page: number }): void } };
};
type MapWindow = Window & { kakao?: { maps?: KakaoMaps } };
let loading: Promise<KakaoMaps> | null = null;
export function loadKakaoMaps(key = import.meta.env.VITE_KAKAO_MAP_JAVASCRIPT_KEY as string | undefined): Promise<KakaoMaps> {
  if (document.documentElement.dataset.autoDemoFrame)
    return import("../../../app/demo/demoMap").then(module => module.demoMaps);
  if (!key || !/^[a-zA-Z0-9]{32}$/.test(key)) return Promise.reject(new Error("지도 설정이 필요해요. 서비스 담당자에게 카카오 지도 설정을 확인해 주세요."));
  const ready = (window as MapWindow).kakao?.maps;
  if (ready?.services?.Geocoder) return Promise.resolve(ready);
  if (loading) return loading;
  const request = new Promise<KakaoMaps>((resolve, reject) => {
    const script = document.createElement("script");
    script.async = true; script.src = "https://dapi.kakao.com/v2/maps/sdk.js?autoload=false&libraries=services&appkey=" + encodeURIComponent(key);
    let ended = false;
    const finish = (maps?: KakaoMaps) => {
      if (ended) return; ended = true; globalThis.clearTimeout(timer);
      script.onerror = null; script.onload = null;
      if (maps?.services?.Geocoder) resolve(maps);
      else { script.remove(); reject(new Error("지도를 불러오지 못했어요. 연결 상태와 지도 사용 설정을 확인한 뒤 다시 검색해 주세요.")); }
    };
    const timer = globalThis.setTimeout(() => finish(), 15000);
    script.onerror = () => finish();
    script.onload = () => {
      const maps = (window as MapWindow).kakao?.maps;
      if (!maps?.load) { finish(); return; }
      try { maps.load(() => finish(maps)); } catch { finish(); }
    };
    document.head.append(script);
  });
  loading = request;
  void request.catch(() => { if (loading === request) loading = null; });
  return request;
}

import type { KakaoMaps, KakaoMap, MapPoint } from "../../domains/farm/model/farmKakaoMap";
import { getWorkplaceMap } from "../../domains/farm/model/farmMapLocation";
class Point { private lat:number;private lng:number;constructor(lat:number,lng:number){this.lat=lat;this.lng=lng;} getLat(){return this.lat;} getLng(){return this.lng;} }
class MapView { constructor(container:HTMLElement){
  const preview=getWorkplaceMap("경기도 이천시 장호원읍 샘터길 12",{latitude:37.1311111,longitude:127.5977777});
  const frame=document.createElement("iframe");frame.title="시연 작업장 위치";frame.style.cssText="width:100%;height:100%;border:0;pointer-events:none";
  if(preview)frame.src=preview.previewUrl;container.replaceChildren(frame);
}setCenter(){} relayout(){} }
class Marker { private position:MapPoint; constructor(options:{position:MapPoint}){this.position=options.position;}getPosition(){return this.position;}setPosition(point:MapPoint){this.position=point;}setMap(_map:KakaoMap|null){void _map;}setDraggable(_value:boolean){void _value;} }
export const demoMaps:KakaoMaps={load:callback=>callback(),LatLng:Point,Map:MapView,Marker,
  event:{addListener(){},removeListener(){}},services:{Status:{OK:"OK",ZERO_RESULT:"ZERO_RESULT"},Geocoder:class {addressSearch(address:string,callback:(rows:{address_name:string;x:string;y:string}[],status:string)=>void){callback([{address_name:address,x:"127.5977777",y:"37.1311111"}],"OK");}}}};

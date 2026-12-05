import {useState} from "react";
import {groupFarmCrops} from "../model/farmCropGroups";
import type {CropOption} from "../model/farmCropGroups";
export default function FarmCropPicker({crops,selected,onChange,onError}:{crops:readonly CropOption[];selected:readonly string[];onChange:(codes:string[])=>void;onError:(message:string)=>void}) {
 const [query,setQuery]=useState(""),[active,setActive]=useState("");
 const groups=groupFarmCrops(crops).filter(g=>g.label.includes(query)||g.items.some(c=>c.name.includes(query)));
 const group=groups.find(g=>g.key===active)??groups[0];
 function update(codes:string[]){const unique=[...new Set(codes)];if(unique.length>100){onError("품목은 최대 100개까지 선택할 수 있어요.");return;}onError("");onChange(unique);}
 return <>
  <label><input aria-label="품목 찾기" placeholder="감자, 사과 등 품목 검색" value={query} onChange={e=>{setQuery(e.currentTarget.value);setActive("");}}/></label>
  <div className="farm-crop-column-labels"><span>품목 전체</span><span>세부 품목</span></div>
  <div className="farm-crop-picker">
   <div className="farm-crop-families" role="group" aria-label="품목 전체">{groups.map(g=><button type="button" key={g.key} aria-pressed={group?.key===g.key} onClick={()=>setActive(g.key)}>{g.label}<span>{g.items.filter(c=>selected.includes(c.code)).length||""}</span></button>)}</div>
   <div className="farm-crop-details">{group?<>
    <div className="farm-crop-details-heading"><strong>{group.label}</strong></div>
    <div className="farm-crop-detail-options" role="group" aria-label={group.label+" 세부 품목"}>
     <label className="farm-crop-select-all"><input type="checkbox" checked={group.items.every(c=>selected.includes(c.code))} onChange={e=>{const codes=new Set(group.items.map(c=>c.code));update(e.currentTarget.checked?[...selected,...codes]:selected.filter(code=>!codes.has(code)));}}/><span>전체 선택</span></label>
     {group.items.map(c=><label key={c.code}><input type="checkbox" checked={selected.includes(c.code)} onChange={e=>update(e.currentTarget.checked?[...selected,c.code]:selected.filter(code=>code!==c.code))}/><span>{c.name}</span></label>)}
    </div>
   </>:<p className="farm-crop-no-results">검색 결과가 없어요.</p>}</div>
  </div>
  <div className="farm-active-filters farm-preference-region-tags">{selected.map(code=>{const name=crops.find(c=>c.code===code)?.name??code;return <button type="button" key={code} title={name+" 삭제"} aria-label={name+" 삭제"} onClick={()=>update(selected.filter(c=>c!==code))}>{name} ×</button>;})}</div>
 </>;
}

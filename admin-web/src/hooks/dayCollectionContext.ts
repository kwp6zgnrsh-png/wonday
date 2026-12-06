import {createContext,useContext,useEffect} from "react";
import type {AdminApiError} from "../api/adminApi";
import type {Controller} from "../components/DayCollection";
type Entry={invalidate:(error:AdminApiError)=>void;value?:Controller;error?:AdminApiError;connect:(id:number,onDenied:(error:AdminApiError)=>void)=>()=>void};
export const DayCollectionContext=createContext<Entry|null>(null);
export const useDayCollection=()=>useContext(DayCollectionContext);

export function useDayAccessFailure(error:AdminApiError|null|undefined){const invalidate=useDayCollection()?.invalidate;useEffect(()=>{if(error)invalidate?.(error);},[error,invalidate]);}

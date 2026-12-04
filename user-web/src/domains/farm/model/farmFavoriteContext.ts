import {createContext} from "react";
import type {FarmFavorites} from "../hooks/useFarmFavorites";
export const FarmFavoriteContext=createContext<FarmFavorites|null>(null);

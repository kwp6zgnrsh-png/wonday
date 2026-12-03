import icon0 from './assets/recommend/mobile.png'
import icon1 from './assets/recommend/exchange.png'
import icon2 from './assets/recommend/wallet.png'
import icon3 from './assets/recommend/365.png'
import icon4 from './assets/recommend/benefits.png'
import icon5 from './assets/recommend/atm.png'
const icons:Record<string,string>={"우리WON모바일":icon0,"환전주머니":icon1,"우리WON지갑":icon2,"우리 365":icon3,"혜택 모아보기":icon4,"ATM 찾기":icon5}
export default function RecommendServiceIcon({title}:{title:string}){return <span className="bank-recommend-icon" aria-hidden="true"><img src={icons[title]} alt=""/></span>}

import icon0 from '../../../src/domains/banking/recommend-icons/mobile.png'
import icon1 from '../../../src/domains/banking/recommend-icons/exchange.png'
import icon2 from '../../../src/domains/banking/recommend-icons/wallet.png'
import icon3 from '../../../src/domains/banking/recommend-icons/365.png'
import icon4 from '../../../src/domains/banking/recommend-icons/benefits.png'
import icon5 from '../../../src/domains/banking/recommend-icons/atm.png'
const icons:Record<string,string>={"우리WON모바일":icon0,"환전주머니":icon1,"우리WON지갑":icon2,"우리 365":icon3,"혜택 모아보기":icon4,"ATM 찾기":icon5}
export default function RecommendServiceIcon({title}:{title:string}){return <span className="bank-recommend-icon" aria-hidden="true"><img src={icons[title]} alt=""/></span>}

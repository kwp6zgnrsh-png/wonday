import { useBankHoneyBalance } from './useBankHoneyBalance';
import artwork from './optimized-artwork.js';
import partnerLogos from './partner-logos/optimized.js';
const groupOfferArtwork={card:new URL('./honey-icons/offer-card.png',import.meta.url).href,inclusive:new URL('./honey-icons/offer-inclusive.png',import.meta.url).href};
const pickMdBadge=new URL('./honey-icons/pick-md.png',import.meta.url).href;
const pickArtwork={insurance:new URL('./honey-icons/pick-insurance.png',import.meta.url).href,card:new URL('./honey-icons/pick-card.png',import.meta.url).href,travel:new URL('./honey-icons/pick-travel.png',import.meta.url).href,laliga:new URL('./honey-icons/pick-laliga.png',import.meta.url).href,shopping:new URL('./honey-icons/pick-shopping.png',import.meta.url).href,members:new URL('./honey-icons/pick-members.png',import.meta.url).href};
const insuranceCampaignImages={npay:new URL('./honey-icons/insurance-banner-npay.png',import.meta.url).href,pension:new URL('./honey-icons/insurance-banner-pension.png',import.meta.url).href};
const insuranceBannerSources={diagnosis:artwork.insuranceDiagnosis,npay:artwork.insuranceNpay};
const insuranceCharacterSources={family:artwork.insuranceFamily,dongyang:artwork.insuranceDongyang,abl:artwork.insuranceAbl};
const honeyIconSources={points:new URL('./honey-icons/points.png',import.meta.url).href,deposit:new URL('./honey-icons/deposit.png',import.meta.url).href,insurance:new URL('./honey-icons/insurance.svg',import.meta.url).href,salary:new URL('./honey-icons/salary.svg',import.meta.url).href,game:new URL('./honey-icons/game.png',import.meta.url).href,attendance:new URL('./honey-icons/attendance.png',import.meta.url).href};
import { cloneElement, isValidElement } from "react";
export function createFactory(window) {
const groupTabs = ["꿀 Pick", "보험", "카드", "캐피탈", "증권", "저축은행"];
const productCards = [
  { group: "보험", provider: "동양생명보험", title: "(무)우리WON하는미니상해보험", art: "insurance", icon: "🛡️" },
  { group: "카드", provider: "우리카드", title: "카드의정석2 SUPER", art: "card", icon: "SUPER" },
];
const campaigns = [
  { title: "우리WON트래블", text: "여행 준비를 한곳에서", icon: "🧳", tone: "sky" },
  { title: "우리WON멤버스", text: "일상에서 만나는 꿀머니 혜택", icon: "🪙", tone: "gold" },
  { title: "우리카드 혜택 모아보기", text: "생활 속 카드 혜택을 확인해 보세요", icon: "💳", tone: "lilac" },
  { title: "우리투자증권 LALIGA 원정대 모집", text: "VIP티켓, 항공권, 숙박까지 제공 · AT마드리드 직관 초대!", icon: "✈️", tone: "mint" },
];

const insuranceCampaigns = [
 {title:'미니저축보험 가입하고 네이버페이 받으세요!',text:'한달만 유지해도 원금보장!',art:'npay',tone:'insurance'},
 {title:'열심히 모은 국민연금, 몇살부터 받을 수 있을까요?',text:'수령일 확인하고 커피쿠폰도 받으세요!',art:'pension',tone:'pension'},
];
const insuranceProducts = [
  { category: "건강", provider: "ABL생명", phone: true, title: "(무)우리WON케어간병보험(해약환급금 미지급형)", summary: "치매, 장기요양, 간병비 보장 안내" },
  { category: "건강", provider: "ABL생명", title: "(무)우리WON인터넷5대미니암보험", summary: "5대암 진단 보장 안내" },
  { category: "건강", provider: "동양생명", phone: true, title: "(무)우리WON하는치매간병보험", summary: "치매·장기요양 진단 및 생활자금 안내" },
  { category: "건강", provider: "ABL생명", phone: true, title: "(무)우리WON건강환급보험" },
  { category: "연금/저축", provider: "동양생명", title: "미니저축보험", summary: "미니저축보험 상품 안내" },
  { category: "교통/재해", provider: "동양생명", title: "우리 WON하는 미니상해보험", summary: "일상생활 상해 보장 안내" },
];
const groupOffers = {
  증권: { title: "우리투자증권 쇼핑플러스", text: "쇼핑할수록 쌓이는 꿀머니 혜택", icon: "🛍️" },
  카드: { title: "우리카드", text: "공항라운지 & 여행카드 모음집", art:"card", icon: "💳" },
  우리포용금융: { title: "우리포용금융 36.5도", text: "금융 소외없이 든든한 포용금융", art:"inclusive", icon: "🤝" },
  보험: { title: "우리금융그룹 보험", text: "나를 지켜주는 든든한 보장", icon: "🛡️" },
  캐피탈: { title: "우리금융캐피탈", text: "내 자동차 대출 한도", icon: "🚙" },
  저축은행: { title: "우리금융저축은행", text: "나에게 꼭 맞는 대출", icon: "🐷" },
};

const pointPartners = {
  outgoing: [
    { name: "Npay", company: "네이버파이낸셜", logo: "naver" },
    { name: "SSG PAY", logo: "ssg" },
    { name: "페이코", logo: "payco" },
    { name: "대한항공", logo: "korean" },
    { name: "아시아나 항공", logo: "asiana" },
    { name: "CJ ONE 포인트", logo: "cj" },
    { name: "OK캐시백 포인트", logo: "cashback" },
    { name: "아모레뷰티포인트", logo: "beauty" },
    { name: "지마켓글로벌 스마일페이", company: "지마켓글로벌", logo: "smile" },
    { name: "H.Point", logo: "hpoint" },
    { name: "해피포인트", logo: "happy" },
    { name: "L.POINT", logo: "lpoint" },
    { name: "머니트리", logo: "moneytree", badge: "2% 재적립" },
    { name: "현대오일뱅크", logo: "oil" },
  ],
  incoming: [
    { name: "BC TOP", logo: "bc" },
    { name: "L.POINT", logo: "lpoint" },
    { name: "coupang", logo: "coupang" },
    { name: "시티패스마일리지", logo: "city" },
  ],
};
const notices = {
  "전환 안내": "포인트 조회·전환 기능은 아직 연결되지 않았어요.",
  "ATM 출금 안내": "시연 화면의 ATM 출금 절차를 확인할 수 있어요.",
  "출금하기": "꿀머니 출금 기능은 아직 준비 중이에요.",
  "선물하기": "꿀머니 선물 기능은 아직 준비 중이에요.",
  "자유적금 보유": "시연 상태에서는 자유적금 가입이 필요해요. 실제 가입은 진행되지 않아요.",
  "내 계좌 입금": "보유한 꿀머니를 계좌에 입금하는 메뉴예요. 체험 화면에서는 입금이 진행되지 않아요.",
  "꿀머니 적립/사용안내": "꿀머니는 우리금융그룹에서 제공하는 통합 포인트예요. 이용 조건은 해당 서비스에서 확인할 수 있어요.",
  "내 보험 연결하기": "보험 연결 화면을 소개하는 체험이에요. 개인 보험 정보는 연결되지 않아요.",
  "내 보험 진단하기": "보험 진단 메뉴를 둘러보는 체험이에요. 실제 진단 결과는 제공되지 않아요.",
  "이용내역": "시연 계좌의 카드 이용 내역이 없어요.",
  "즉시결제": "결제 가능 금액 조회 기능은 아직 연결되지 않았어요.",
  "단기카드대출": "화면에 표시된 한도와 이자율은 시연 값이에요.",
  "장기카드대출": "화면에 표시된 한도와 이자율은 시연 값이에요.",
  "유니버설뱅킹 해지": "가입과 해지는 실제 우리WON뱅킹 앱에서 관리할 수 있어요.",
};

function createHoneyPick(element, { useEffect, useRef, useState }) {
  const h = (tag, props, children, key) => {
    const content = children === undefined ? props?.children : children;
    const keyed = Array.isArray(content) ? content.flat(Infinity).map((child, index) => isValidElement(child) && child.key === null ? cloneElement(child, { key: index }) : child) : content;
    return element(tag, { ...props, children: keyed }, key);
  };
  const honeyIcon=(kind,quick=false)=>h('img',{className:quick?'honey-quick-art':'honey-earn-art',src:honeyIconSources[kind],alt:'','aria-hidden':true});
  return function HoneyPick({ name, onBack }) {
    const honey = useBankHoneyBalance();
    const balanceText = honey.loading ? "조회 중…" : honey.balance === null ? "조회 필요" : honey.balance.toLocaleString("ko-KR") + " P";
    const [tab, setTab] = useState("꿀 Pick");
    const [offer, setOffer] = useState("증권");
    const [banner, setBanner] = useState(0);
    const [playing, setPlaying] = useState(() => !window.matchMedia("(prefers-reduced-motion: reduce)").matches);
    const [notice, setNotice] = useState(null);
    const [convertingPoints, setConvertingPoints] = useState(false);
    const [pointDirection, setPointDirection] = useState("outgoing");
    const [selectedPartner, setSelectedPartner] = useState(null);
    const [pointChecks, setPointChecks] = useState([false, false]);
    const [pointTerm, setPointTerm] = useState(null);
    const [amountPartner, setAmountPartner] = useState(null);
    const [pointAmount, setPointAmount] = useState("");
    const pointOpener = useRef(null);
    const [usageOpen, setUsageOpen] = useState(false);
    const [usagePage, setUsagePage] = useState(null);
    const usageTrigger = useRef(null);
    const [cardType, setCardType] = useState("신용카드");
    const [cardCategory, setCardCategory] = useState("전체");
    const [favorites, setFavorites] = useState({});
    const [insuranceCategory, setInsuranceCategory] = useState("건강");
    const [insuranceExpanded,setInsuranceExpanded]=useState(false);
    const scroll = useRef(null);
    const pointList = useRef(null);
    const opener = useRef(null);
    const activeCampaigns = insuranceCampaigns;
    const campaign = activeCampaigns[banner % activeCampaigns.length];
    const selectedOffer = groupOffers[offer];
    useEffect(() => {
      if (convertingPoints || !playing || (tab !== "꿀 Pick" && tab !== "보험")) return;
      const timer = window.setInterval(() => setBanner(current => (current + 1) % activeCampaigns.length), 5500);
      return () => window.clearInterval(timer);
    }, [convertingPoints, playing, tab, activeCampaigns.length]);

    function showNotice(title, event, message = notices[title] || "우리금융그룹 혜택을 소개하는 체험 화면이에요.") {
      opener.current = event.currentTarget;
      setNotice({ title, message });
    }

    function closeNotice() {
      setNotice(null);
      opener.current?.focus();
    }

    function action(title, className, children) {
      return h("button", { type: "button", className, onClick: event => showNotice(title, event) }, children);
    }

    function changeTab(next) {
      if (next !== "꿀 Pick" && next !== "보험") return;
      if (next === tab) return;
      setTab(next);
      setInsuranceExpanded(false);
      setBanner(0);
      scroll.current?.scrollTo(0, 0);
    }


    function noticeDialog() {
      return notice && h("div", { className: "honey-overlay", onClick: closeNotice }, [
        h("section", { role: "dialog", "aria-modal": true, "aria-label": notice.title, onKeyDown: event => { if (event.key === "Escape") closeNotice(); }, onClick: event => event.stopPropagation() }, [
          h("h2", {}, notice.title),
          h("p", {}, notice.message),
          h("button", { type: "button", autoFocus: true, onClick: closeNotice }, "확인"),
        ]),
      ]);
    }

    function openPointConversion() {
      setPointDirection("outgoing");
      setConvertingPoints(true);
    }

    function choosePointDirection(direction) {
      if (direction === pointDirection) return;
      setPointDirection(direction);
      pointList.current?.scrollTo({ top: 0, behavior: "instant" });
    }


    function openPointTerms(partner, event) {
      pointOpener.current = event.currentTarget;
      setSelectedPartner(partner);
      setPointChecks([false, false]);
      setPointTerm(null);
    }

    function closePointTerms() {
      setSelectedPartner(null);
      setPointTerm(null);
      pointOpener.current?.focus();
    }

    function pointConsent() {
      if (!selectedPartner) return null;
      const company = selectedPartner.company || selectedPartner.name;
      const prefix = selectedPartner.name + " 포인트 전환을 위한 개인(신용)정보 제공 동의";
      const terms = [
        prefix + "(우리카드가 " + company + "에 제공)",
        prefix + "(" + company + "에서 우리카드에 제공)",
      ];
      const allChecked = pointChecks.every(Boolean);

      return h("div", { className: "honey-overlay honey-point-consent-overlay", onClick: closePointTerms }, [
        h("section", {
          role: "dialog", "aria-modal": true, "aria-labelledby": "point-consent-title",
          className: "honey-point-consent", onClick: event => event.stopPropagation(),
          onKeyDown: event => { if (event.key === "Escape") pointTerm === null ? closePointTerms() : setPointTerm(null); },
        }, [
          h("header", {}, [
            h("h2", { id: "point-consent-title" }, pointTerm === null
              ? ["서비스 이용을 위해", h("br", {}), "약관에 동의해 주세요"] : "약관 상세"),
            h("button", {
              type: "button", className: "honey-point-close", "aria-label": pointTerm === null ? "닫기" : "약관 목록으로",
              onClick: pointTerm === null ? closePointTerms : () => setPointTerm(null), autoFocus: true,
            }, "×"),
          ]),
          pointTerm === null ? [
            h("label", { className: "honey-point-check-all" }, [
              h("input", { type: "checkbox", checked: allChecked, onChange: event => setPointChecks([event.target.checked, event.target.checked]) }),
              "전체 동의하기",
            ]),
            h("ul", { className: "honey-point-terms" }, terms.map((term, index) =>
              h("li", {}, [
                h("label", {}, [
                  h("input", {
                    type: "checkbox", checked: pointChecks[index],
                    onChange: event => {
                      const checked = event.target.checked;
                      setPointChecks(current => current.map((value, i) => i === index ? checked : value));
                    },
                  }),
                  h("span", {}, term),
                ]),
                h("button", { type: "button", "aria-label": (index + 1) + "번째 약관 자세히 보기", onClick: () => setPointTerm(index) }, "›"),
              ], term))),
            h("p", { className: "honey-point-info" }, "포인트 전환 화면을 둘러보기 위한 시연 약관이에요. 입력 정보는 제휴사에 제공되지 않아요."),
            h("button", {
              type: "button", className: "honey-point-continue", disabled: !allChecked,
              onClick: () => {
                setPointAmount("");
                setAmountPartner(selectedPartner);
                setSelectedPartner(null);
              },
            }, "확인했어요"),
          ] : [
            h("p", { className: "honey-point-term-detail" }, terms[pointTerm]),
            h("p", { className: "honey-point-info" }, "시연용 약관이에요. 개인(신용)정보는 수집하거나 제휴사에 제공하지 않아요."),
            h("button", { type: "button", className: "honey-point-continue", onClick: () => setPointTerm(null) }, "목록으로"),
          ],
        ]),
      ]);
    }

    function pointAmountScreen() {
      const outgoing = pointDirection === "outgoing";
      const title = outgoing ? "제휴사 포인트로 전환" : "꿀머니로 전환";
      return h("section", { className: "honey-screen honey-amount-screen", lang: "ko" }, [
        h("header", { className: "honey-header" }, [
          h("button", { type: "button", "aria-label": "뒤로", onClick: () => setAmountPartner(null) }, "‹"),
          h("h1", {}, title),
          action("전환 안내", "honey-usage-info", "안내"),
        ]),
        h("main", { className: "honey-amount-main" }, [
          h("span", { className: "honey-amount-coin", "aria-hidden": true }, "P"),
          h("p", { className: "honey-amount-partner" }, amountPartner.name),
          h("p", { className: "honey-amount-available" }, ["전환 가능 ", h("strong", {}, "미연동")]),
          h("input", {
            type: "text", inputMode: "none", autoComplete: "off", "aria-label": "전환 금액", placeholder: "금액 입력",
            value: pointAmount ? Number(pointAmount).toLocaleString("ko-KR") : "",
            onChange: event => setPointAmount(event.target.value.replace(/\D/g, "").slice(0, 9)),
          }),
          h("div", { className: "honey-amount-keypad", "aria-label": "금액 입력 키패드" },
            ["1", "2", "3", "4", "5", "6", "7", "8", "9", null, "0", "backspace"].map((key, index) => key === null
              ? h("span", { "aria-hidden": true }, undefined, index)
              : h("button", {
                type: "button", "aria-label": key === "backspace" ? "한 자리 지우기" : key,
                onClick: () => setPointAmount(current => key === "backspace" ? current.slice(0, -1) : (current + key).replace(/^0+(?=\d)/, "").slice(0, 9)),
              }, key === "backspace" ? "⌫" : key, key))),
          h("button", { type: "button", className: "honey-point-continue", disabled: true }, "다음"),
        ]),
        noticeDialog(),
      ]);
    }

    function pointConversion() {
      const outgoing = pointDirection === "outgoing";
      return h("section", { className: "honey-screen honey-point-screen", lang: "ko" }, [
        h("header", { className: "honey-header" }, [
          h("button", { type: "button", onClick: () => setConvertingPoints(false), "aria-label": "뒤로" }, "‹"),
          h("h1", {}, "꿀머니 전환"),
        ]),
        h("nav", { className: "honey-tabs honey-point-tabs", "aria-label": "포인트 전환 방향" },
          [["outgoing", "제휴사 포인트로 전환"], ["incoming", "꿀머니로 전환"]].map(([direction, label]) =>
            h("button", { type: "button", "aria-pressed": direction === pointDirection, onClick: () => choosePointDirection(direction) }, label, direction))),
        h("main", { className: "honey-scroll honey-point-list", ref: pointList, "aria-label": "전환 제휴사" }, [
          h("ul", {}, pointPartners[pointDirection].map(partner =>
            h("li", { className: "honey-point-row" }, [
              h("span", { className: "honey-point-mark", "data-partner": partner.logo, "aria-hidden": true }, h("img", { src: partnerLogos[partner.logo], alt: "", width: 34, height: 34 })),
              h("div", { className: "honey-point-details" }, [
                h("div", { className: "honey-point-name" }, [h("strong", {}, partner.name), partner.badge && h("b", { className: "honey-point-badge" }, partner.badge)]),
                outgoing && h("small", {}, "전환 가능"),
              ]),
              h("button", {
                type: "button", className: "honey-point-action", "aria-label": partner.name + " 전환",
                onClick: event => openPointTerms(partner, event),
              }, "전환"),
            ], partner.name))),
        ]),
        pointConsent(),
      ]);
    }


    function openUsage() {
      setUsageOpen(true);
    }

    function closeUsage() {
      setUsageOpen(false);
      usageTrigger.current?.focus();
    }

    function usageSheet() {
      if (!usageOpen) return null;
      return h("div", { className: "honey-overlay honey-usage-overlay", onClick: closeUsage }, [
        h("section", {
          className: "honey-usage-sheet", role: "dialog", "aria-modal": true, "aria-labelledby": "honey-usage-title",
          onClick: event => event.stopPropagation(),
          onKeyDown: event => {
            if (event.key === "Escape") closeUsage();
            if (event.key !== "Tab") return;
            const buttons = event.currentTarget.querySelectorAll("button");
            const first = buttons[0];
            const last = buttons[buttons.length - 1];
            if (event.shiftKey && document.activeElement === first) {
              event.preventDefault();
              last.focus();
            } else if (!event.shiftKey && document.activeElement === last) {
              event.preventDefault();
              first.focus();
            }
          },
        }, [
          h("header", {}, [
            h("h2", { id: "honey-usage-title" }, "꿀머니, 다른 방법으로 사용하기"),
            h("button", { className: "honey-usage-close", type: "button", "aria-label": "닫기", autoFocus: true, onClick: closeUsage }, "×"),
          ]),
          h("ul", {}, [
            ["atm", "ATM 출금하기"],
            ["gift", "다른사람에게 선물하기"],
            ["savings", "꿀머니 적금으로 넣기"],
          ].map(([page, label]) => h("li", {}, h("button", {
            type: "button", className: "honey-usage-option", onClick: () => setUsagePage(page),
          }, [
            h("span", { className: "honey-usage-option-label" }, [
              label,
              page === "savings" && h("span", { className: "honey-usage-tags" }, [h("b", {}, "앱테크"), h("b", {}, "우리카드 이용자 한정")]),
            ]),
            h("span", { "aria-hidden": true }, "›"),
          ]), page))),
        ]),
      ]);
    }

    function usageBalance(rows) {
      return h("dl", { className: "honey-usage-balance" }, rows.map(([title, value]) =>
        h("div", {}, [h("dt", {}, title), h("dd", {}, value)], title)));
    }

    function atmUsage() {
      return h("main", { className: "honey-scroll honey-usage-content" }, [
        usageBalance([["내 꿀머니", balanceText], ["오늘 출금 가능 꿀머니", "미연동"]]),
        h("section", { className: "honey-atm-guide" }, [
          h("h2", {}, "우리은행 ATM 이용 방법"),
          h("ol", {}, [
            h("li", {}, [
              h("p", {}, ["우리은행 ATM에서 ", h("strong", {}, "‘우리WON꿀머니’"), "를 선택한 후 ", h("strong", {}, "‘우리WON꿀머니 출금’"), "을 선택해 주세요."]),
              h("div", { className: "honey-atm-art", "aria-hidden": true }, [
                h("strong", {}, "우리은행"),
                h("div", {}, [
                  h("i", {}), h("i", {}), h("i", {}), h("i", {}),
                  h("span", {}, "우리WON꿀머니"),
                ]),
              ]),
            ]),
            h("li", {}, [h("strong", {}, "생년월일"), "을 입력해 주세요."]),
            h("li", {}, ["휴대폰에 보이는 ", h("strong", {}, "인증번호 6자리"), "를 ATM에 입력해 주세요."]),
            h("li", {}, "출금하고자 하는 금액을 입력하면 출금돼요."),
          ]),
        ]),
        action("출금하기", "honey-usage-primary", "출금하기"),
      ]);
    }

    function giftUsage() {
      return h("main", { className: "honey-scroll honey-usage-content" }, [
        usageBalance([["내 꿀머니", balanceText], ["선물할 수 있는 꿀머니", "미연동"]]),
        h("section", { className: "honey-gift-guide" }, [
          h("span", { "aria-hidden": true }, "🎁"),
          h("h2", {}, "꿀머니를 선물해 보세요"),
          h("p", {}, "선물할 수 있는 꿀머니와 이용 방법을 확인할 수 있어요."),
        ]),
        action("선물하기", "honey-usage-primary", "선물하기"),
      ]);
    }

    function savingsUsage() {
      const checks = [
        { icon: "WON", label: "우리WON 멤버스 가입", status: "가입완료" },
        { icon: "₩", label: "자유적금 보유", status: "가입필요", needsAction: true },
        { icon: "▤", label: "꿀머니 적립되는 우리카드 보유", status: "카드 발급 완료" },
        { icon: "✓", label: "우리WON인증서 발급", status: "인증서 발급 완료" },
      ];
      return h("main", { className: "honey-scroll honey-usage-content honey-savings-content" }, [
        h("h2", {}, ["꿀머니적금 서비스를", h("br", {}), "이용할 수 있는지 확인할게요"]),
        h("ul", {}, checks.map(check => {
          const content = [
            h("span", { className: "honey-savings-icon", "aria-hidden": true }, check.icon),
            h("div", {}, [h("strong", {}, check.label), h("small", {}, check.status)]),
            h("span", { className: "honey-savings-status", "aria-hidden": true }, check.needsAction ? "›" : "✓"),
          ];
          return h("li", {}, check.needsAction
            ? action("자유적금 보유", "honey-savings-check honey-savings-check--action", content)
            : h("div", { className: "honey-savings-check" }, content), check.label);
        })),
        h("p", { className: "honey-savings-note" }, "※ 가입·발급 후 지금 화면으로 돌아와 주세요."),
      ]);
    }

    function usageDetails() {
      const title = { atm: "ATM 출금", gift: "꿀머니 선물하기", savings: "꿀머니적금 서비스" }[usagePage];
      return h("section", { className: "honey-screen honey-usage-page", lang: "ko" }, [
        h("header", { className: "honey-header" }, [
          h("button", { type: "button", onClick: () => setUsagePage(null), "aria-label": "뒤로", autoFocus: true }, "‹"),
          h("h1", {}, title),
          usagePage === "atm" && action("ATM 출금 안내", "honey-usage-info", "안내"),
        ]),
        usagePage === "atm" ? atmUsage() : usagePage === "gift" ? giftUsage() : savingsUsage(),
        noticeDialog(),
      ]);
    }

    function product(item) {
      return h("article", { className: "honey-product" }, [
        action(item.title, "honey-product-art honey-product-art--" + item.art, [
          h("img", {className:"honey-pick-product-image",src:pickArtwork[item.art],alt:"","aria-hidden":true}),
          h("span", { className: "honey-sr-only" }, item.title),
        ]),
        h("img", { className: "honey-pick-badge honey-pick-badge-image",src:pickMdBadge,alt:"MD PICK" }),
        h("p", {}, item.provider),
        h("h3", {}, item.title),
      ], item.title);
    }


    function cardIllustration() {
      return h("span", { className: "honey-card-mini", "aria-hidden": true });
    }

    function cardService(title, description, rate, token, tone) {
      return action(title, "honey-card-loan honey-card-loan--" + tone, [
        h("strong", {}, title),
        h("span", { className: "honey-card-loan-copy" }, description),
        h("span", { className: "honey-card-loan-art", "aria-hidden": true }, token),
        h("dl", {}, [
          h("div", {}, [h("dt", {}, "나의 한도"), h("dd", {}, "0만원")]),
          h("div", {}, [h("dt", {}, "적용이자율"), h("dd", {}, rate + "%", title)]),
        ]),
      ]);
    }

    function cardTab() {
      const credit = cardType === "신용카드";
      const recommendation = credit ? "카드의정석2 SUPER" : "우리카드 계좌결제 체크카드";
      const showRecommendation = credit ? ["전체", "외식", "쇼핑", "교통/통신"].includes(cardCategory) : cardCategory === "전체";
      const customer = name ? name + "님" : "고객님";

      return h("div", { className: "honey-card-tab" }, [
        h("section", { className: "honey-card-overview" }, [
          h("div", { className: "honey-card-payment" }, [
            h("p", {}, "12월 1일 결제예상금액"),
            h("strong", {}, "미연동"),
            h("div", { className: "honey-bee honey-card-bee", "aria-hidden": true }, [
              h("span", { className: "honey-bee-wing" }),
              h("span", { className: "honey-bee-body" }),
              h("span", { className: "honey-bee-head" }, "• ᴗ •"),
              cardIllustration(),
            ]),
            h("div", { className: "honey-card-payment-actions" }, [
              action("이용내역", "", [h("span", { "aria-hidden": true }, "▤"), "이용내역"]),
              action("즉시결제", "", [h("span", { "aria-hidden": true }, "₩"), "즉시결제"]),
            ]),
          ]),
          h("div", { className: "honey-card-benefits" }, [
            h("h2", {}, action("이번 달 카드 혜택", "", [customer, h("span", { "aria-hidden": true }, " ›")])),
            h("p", {}, "이번달 우리카드에서 이만~큼 혜택받고 있어요!"),
            h("ul", { className: "honey-card-benefit-list" }, [
              h("li", {}, [h("span", { "aria-hidden": true }, "₩"), "금액할인", h("strong", {}, "미연동")]),
              h("li", {}, [h("span", { className: "honey-card-benefit-points", "aria-hidden": true }, "P"), "꿀머니", h("strong", {}, "미연동")]),
              h("li", {}, [h("span", { className: "honey-card-benefit-miles", "aria-hidden": true }, "✈"), "마일리지", action("마일리지 확인하기", "", "마일리지 확인하기")]),
            ]),
          ]),
        ]),
        h("section", { className: "honey-card-management" }, [
          h("article", { className: "honey-card-owned" }, [
            h("div", { className: "honey-card-owned-head" }, [
              cardIllustration(),
              h("div", {}, [
                h("h2", {}, "우리카드 계좌결제 체크카드"),
                h("p", {}, [h("b", {}, "본인"), " 1666"]),
              ]),
              action("카드 변경", "honey-card-change", "카드 변경"),
            ]),
            h("div", { className: "honey-card-unavailable" }, [
              h("span", { "aria-hidden": true }, "🦦"),
              h("p", {}, "이 카드는 기준실적에 따른 혜택을 제공해 드리는 게 어려워요"),
            ]),
          ]),
          h("h2", { className: "honey-card-management-title" }, [h("span", { "aria-hidden": true }, "💳"), "내 카드 관리"]),
          h("div", { className: "honey-card-manage-grid" }, [
            "보유카드 조회", "카드 실적 조회", "분실/재발급", "한도 변경", "결제일 변경", "결제 계좌 변경",
          ].map(title => h("button", { type: "button", onClick: event => showNotice(title, event) }, title, title))),
        ]),
        h("section", { className: "honey-section honey-card-finance" }, [
          h("h2", {}, "우리카드 금융서비스가 도와드릴게요"),
          h("p", { className: "honey-card-sample" }, "캡처에 나온 시연용 한도와 이자율이에요."),
          cardService("단기카드대출", "현금이 급할 때", "18.40", "₩", "short"),
          cardService("장기카드대출", "목돈이 필요할 때", "0.00", "▦", "long"),
        ]),
        h("section", { className: "honey-section honey-card-recommend" }, [
          h("div", { className: "honey-section-heading" }, [h("h2", {}, "이런 카드 어떠세요?"), action("카드발급조회", "", "카드발급조회 ›")]),
          h("div", { className: "honey-card-types", "aria-label": "추천 카드 유형" },
            ["신용카드", "체크카드"].map(type => h("button", {
              type: "button", "aria-pressed": type === cardType, onClick: () => { setCardType(type); setCardCategory("전체"); },
            }, type, type))),
          h("div", { className: "honey-pills honey-card-categories", "aria-label": "카드 혜택" },
            ["전체", "외식", "쇼핑", "교통/통신", "문화"].map(category => h("button", {
              type: "button", "aria-pressed": category === cardCategory, onClick: () => setCardCategory(category),
            }, category, category))),
          showRecommendation ? h("article", { className: "honey-card-listing" }, [
            h("div", { className: "honey-card-listing-head" }, [
              h("span", {}, credit ? "신용" : "체크"),
              credit && h("b", {}, "실적조건없음"),
              h("button", {
                type: "button", "aria-label": "관심 카드", "aria-pressed": Boolean(favorites[recommendation]),
                onClick: () => setFavorites(current => ({ ...current, [recommendation]: !current[recommendation] })),
              }, favorites[recommendation] ? "♥" : "♡"),
            ]),
            action(recommendation, "honey-card-recommend-link", [cardIllustration(), recommendation]),
          ]) : h("p", { className: "honey-card-empty" }, "이 조건에 해당하는 예시 카드가 없어요."),
        ]),
      ]);
    }


    function campaignBanner(className) {
      if(tab==='보험'||tab==='꿀 Pick')return h('article',{className:className+' honey-reference-campaign'},[
       h('img',{className:'honey-reference-campaign-image',src:insuranceCampaignImages[campaign.art],alt:campaign.title+' '+campaign.text}),
       h('div',{className:'honey-campaign-controls honey-reference-controls'},[
        h('div',{className:'honey-reference-pager'},[
         h('button',{type:'button','aria-label':'이전 혜택',onClick:()=>setBanner((banner+activeCampaigns.length-1)%activeCampaigns.length)},h('svg',{viewBox:'0 0 20 20',fill:'none',stroke:'currentColor',strokeWidth:2,'aria-hidden':true},h('path',{d:'m12 4-6 6 6 6',strokeLinecap:'round',strokeLinejoin:'round'}))),
         h('span',{'aria-live':'polite'},(banner%activeCampaigns.length+1)+' / '+activeCampaigns.length),
         h('button',{type:'button','aria-label':'다음 혜택',onClick:()=>setBanner((banner+1)%activeCampaigns.length)},h('svg',{viewBox:'0 0 20 20',fill:'none',stroke:'currentColor',strokeWidth:2,'aria-hidden':true},h('path',{d:'m8 4 6 6-6 6',strokeLinecap:'round',strokeLinejoin:'round'}))),
        ]),
        h('button',{type:'button',className:'honey-reference-play','aria-label':playing?'자동 전환 일시정지':'자동 전환 재생',onClick:()=>setPlaying(!playing)},playing?'Ⅱ':'▶'),
       ]),
      ]);

      return h("article", { className: className + " honey-campaign honey-campaign--" + campaign.tone }, [
        h("h2", {}, campaign.title),
        h("p", {}, campaign.text),
        campaign.tone === 'insurance' ? h('div',{className:'honey-insurance-npay-art','aria-hidden':true},[
          h('img',{src:insuranceBannerSources.npay,alt:''}),
          h('div',{className:'honey-insurance-npay-coupon'},[h('span',{},'N pay 포인트'),h('strong',{},'30,000원')]),
        ]) : h("span", { className: "honey-campaign-icon", "aria-hidden": true }, campaign.icon),
        h("div", { className: "honey-campaign-controls" }, [
          h("button", { type: "button", "aria-label": "이전 혜택", onClick: () => setBanner((banner + activeCampaigns.length - 1) % activeCampaigns.length) }, "‹"),
          h("span", {}, (banner + 1) + " / " + activeCampaigns.length),
          h("button", { type: "button", "aria-label": "다음 혜택", onClick: () => setBanner((banner + 1) % activeCampaigns.length) }, "›"),
          h("button", { type: "button", "aria-label": playing ? "자동 전환 일시정지" : "자동 전환 재생", onClick: () => setPlaying(!playing) }, playing ? "Ⅱ" : "▶"),
        ]),
      ]);
    }

    function insuranceTab() {
      const products = insuranceProducts.filter(item => item.category === insuranceCategory);
      return h("div", { className: "honey-insurance-tab" }, [
        h("section", { className: "honey-wonday-payment" }, [
          h("div", { className: "honey-balance" }, [
            h("img", { className: "honey-mascot", src: new URL("./honey-mascot.png", import.meta.url).href, alt: "", "aria-hidden": true }),
            h("h2", {}, ["우리 WON데이 보험료", h("br", {}), "꿀머니로 납부하기"]),
          ]),
          h("button", { type: "button", onClick: () => window.parent.postMessage({ type: "wonday:pay-premium" }, window.location.origin) }, "꿀머니로 납부하기 →"),
        ]),
        h("section", { className: "honey-insurance-intro" }, [
          h("p", {}, "더 든든해진 우리,"),
          h("h2", {}, ["동양생명·ABL생명이", h("br", {}), "우리금융그룹의 새 가족이 되었어요"]),
          h("div", { className: "honey-insurance-family", "aria-hidden": true }, h("img", {src:insuranceCharacterSources.family,alt:""})),
          action("내 보험 연결하기", "honey-insurance-connect", "내 보험 연결하기"),
        ]),
        h("section", { className: "honey-section honey-insurance-mini" }, [
          h("h2", {}, ["알아두면 든든한, 생활 속 ", h("em", {}, "mini 보험")]),
          h("div", { className: "honey-insurance-tiles" }, [
            action("우리 WON하는 미니상해보험", "honey-insurance-tile honey-insurance-tile--blue", [
              h("span", {}, "동양생명"), h("strong", {}, "우리 WON하는 미니상해보험"), h("small", {}, "가볍지만 꼭 필요한 보장!"), h("img", {className:"honey-insurance-tile-characters",src:insuranceCharacterSources.dongyang,alt:"","aria-hidden":true}),
            ]),
            action("우리WON더담은 꼼꼼한 암보험", "honey-insurance-tile honey-insurance-tile--red", [
              h("span", {}, "ABL생명"), h("strong", {}, "우리WON더담은 꼼꼼한 암보험"), h("small", {}, "다양한 선택특약!"), h("img", {className:"honey-insurance-tile-characters",src:insuranceCharacterSources.abl,alt:"","aria-hidden":true}),
            ]),
          ]),
        ]),
        h("section", { className: "honey-section honey-insurance-tools" }, [
          h("article", { className: "honey-insurance-diagnosis" }, [
            h("h2", {}, ["혹시,", h("br", {}), "내 보험에 빈틈이 있다면?"]),
            h("p", {}, "우리가 든든하게 메워드릴게요!"),
            action("내 보험 진단하기", "", "내 보험 진단하기 ›"),
            h("img", { className: "honey-insurance-diagnosis-art",src:insuranceBannerSources.diagnosis,alt:"","aria-hidden":true }),
          ]),
          campaignBanner("honey-insurance-campaign"),
        ]),
        h("section", { className: "honey-section honey-insurance-list" }, [
          h("h2", {}, "이런 상품 어떠세요?"),
          h("div", { className: "honey-pills honey-insurance-filters", "aria-label": "보험 상품 분류" },
            ["건강", "어린이", "연금/저축", "교통/재해"].map(category => h("button", {
              type: "button", "aria-pressed": category === insuranceCategory, "data-banking-available":true, onClick: () => {setInsuranceCategory(category);setInsuranceExpanded(false)},
            }, category, category))),
          products.length ? products.slice(0,insuranceExpanded?products.length:2).map(item => h("article", { className: "honey-insurance-product" }, [
            h("div", { className: "honey-insurance-product-head" }, [
              h("span", { className: item.provider === "ABL생명" ? "is-abl" : "" }, item.provider),
              item.phone && h("b", {}, "전화상담"),
            ]),
            h("div", { className: "honey-insurance-product-row" }, [
              action(item.title, "honey-insurance-name", [h("strong", {}, item.title), item.summary && h("small", {}, item.summary)]),
              h("button", {
                type: "button", "data-banking-available":true, className: "honey-insurance-favorite", "aria-label": item.title + " 관심 상품",
                "aria-pressed": Boolean(favorites[item.title]),
                onClick: () => setFavorites(current => ({ ...current, [item.title]: !current[item.title] })),
              }, favorites[item.title] ? "♥" : "♡"),
            ]),
          ], item.title)) : h("p", { className: "honey-card-empty" }, "이 분류에 표시할 예시 상품이 없어요."),
          products.length>2 && !insuranceExpanded && h('button',{type:'button',className:'honey-insurance-more','data-banking-available':true,onClick:()=>setInsuranceExpanded(true)},'더보기'),
        ]),
      ]);
    }

    function offerCard(item) {
      return action(item.title, "honey-offer-card", [
        h("strong", {}, item.title),
        h("span", { className: "honey-offer-copy" }, item.text),
        (item === groupOffers.증권 || item.art) ? h("img",{className:"honey-group-offer-image",src:item.art?groupOfferArtwork[item.art]:pickArtwork.shopping,alt:"","aria-hidden":true}) : h("span", { className: "honey-offer-art", "aria-hidden": true }, item.icon),
      ]);
    }

    if (amountPartner) return pointAmountScreen();
    if (convertingPoints) return pointConversion();
    if (usagePage) return usageDetails();

    return h("section", { className: "honey-screen", lang: "ko" }, [
      h("header", { className: "honey-header" }, [
        h("button", { type: "button", onClick: onBack, "aria-label": "뒤로" }, "‹"),
        h("h1", {}, tab === "보험" ? "유니버설뱅킹" : "우리금융그룹"),
      ]),
      h("nav", { className: "honey-tabs", "aria-label": "우리금융그룹 서비스" },
        groupTabs.map(label => h("button", { type: "button", disabled: label !== "꿀 Pick" && label !== "보험", "aria-pressed": tab === label, onClick: () => changeTab(label) }, label, label))),
      h("main", { className: "honey-scroll", ref: scroll }, tab === "꿀 Pick" ? [
        h("section", { className: "honey-hero" }, [
          h("p", { className: "honey-callout" }, "꿀머니 확인하고, 그룹사 혜택도 Pick!"),
          h("div", { className: "honey-balance" }, [
            h("img", { className: "honey-mascot", src: new URL("./honey-mascot.png", import.meta.url).href, alt: "", "aria-hidden": true }),
            h("div", {}, [
              h("p", {}, [name ? name + "님의" : "고객님의", h("br", {}), "꿀단지는 달콤해지는 중"]),
              h("div", { className: "honey-wallet-heading" }, [h("strong", { className: "honey-wallet-balance", "aria-live": "polite" }, balanceText), h("button", { type: "button", "data-banking-available": true, className: "honey-wallet-refresh", "aria-label": "잔액 새로고침", title: "잔액 새로고침", disabled: honey.loading, onClick: () => void honey.refresh() }, h("svg", { viewBox: "0 0 24 24", width: 18, height: 18, fill: "none", stroke: "currentColor", strokeWidth: 1.8, strokeLinecap: "round", strokeLinejoin: "round", "aria-hidden": true }, [h("path", { d: "M20 7v5h-5M4 17v-5h5" }), h("path", { d: "M6.1 7a7 7 0 0 1 11.6-1L20 9M4 15l2.3 3A7 7 0 0 0 17.9 17" })]))]),
            ]),
          ]),
          h("div", { className: "honey-wallet-status" }, [

            honey.error && h("p", { role: "alert" }, honey.error),
          ]),
          h("div", { className: "honey-quick" }, [
            h("button", { type: "button", className: "honey-attention", onClick: openPointConversion }, [honeyIcon("points",true), "다른 포인트 전환"]),
            action("내 계좌 입금", "honey-deposit", [honeyIcon("deposit",true), "내 계좌 입금"]),
          ]),
          h("button", { type: "button", ref: usageTrigger, className: "honey-tip", onClick: openUsage, "aria-haspopup": "dialog", "aria-expanded": usageOpen }, [h("b", {}, "Tip"), "꿀머니, 이렇게도 쓸 수 있어요", h("span", { "aria-hidden": true }, "›")]),
        ]),
        h("section", { className: "honey-section" }, [
          h("div", { className: "honey-section-heading" }, [h("h2", {}, "WON데이 서비스 바로가기"), action("꿀머니 적립/사용안내", "", "ⓘ 꿀머니 적립/사용안내")]),
          h("div", { className: "honey-earn" }, [
            h("div", { className: "honey-earn-row honey-earn-row--wonday" }, [
              honeyIcon("insurance"),
              h("strong", {}, "WONDAY 보험 가입하기"),
              h("button", {
                type: "button", className: "honey-get", "aria-label": "WONDAY 보험 가입하기",
                onClick: () => window.parent.postMessage({ type: "wonday:open-insurance" }, window.location.origin),
              }, "Get 꿀"),
            ]),
            h("div", { className: "honey-earn-row" }, [
              honeyIcon("salary"),
              h("strong", {}, "우리은행 급여 계좌 등록하기"),
              h("button", { type: "button", className: "honey-get honey-get--salary", "aria-label": "우리은행 급여 계좌 등록하기",
                onClick: () => window.parent.postMessage({ type: "wonday:register-salary-account" }, window.location.origin),
              }, "Get 꿀"),
            ]),
            ...[["game", "게임 한 판, 꿀 한 스푼"],
            ["attendance", "출첵, 광고보고 꿀 받기"],
          ].map(([icon, title]) => h("div", { className: "honey-earn-row" }, [
            honeyIcon(icon),
            h("strong", {}, title),
            action(title, "honey-get", "Get 꿀"),
          ], title)),
          ]),
        ]),
        h("section", { className: "honey-section" }, [
          h("h2", {}, "우리금융그룹 Pick"),
          h("div", { className: "honey-products" }, productCards.map(product)),
        ]),
        h("section", { className: "honey-travel" }, [
          h("h2", {}, ["해외여행 준비?", h("br", {}), "우리WON트래블이면 충분해!"]),
          h("p", {}, ["항공, 호텔, 환전, 라운지부터", h("br", {}), "usim, 여행자 보험까지",h("br",{}),"우리WON트래블에 다 있어"]),
          action("WON트래블", "honey-travel-link", "WON트래블 바로가기"),
          h("img", {className:"honey-pick-travel-image",src:pickArtwork.travel,alt:"","aria-hidden":true}),
        ]),
        h("section", { className: "honey-section honey-campaign-section" }, [
          campaignBanner("honey-pick-campaign"),
        ]),
        h("section", { className: "honey-section" }, [
          h("h2", {}, "우리금융그룹 모아보기"),
          h("div", { className: "honey-pills honey-group-offer-tabs" },
            ["증권", "카드", "우리포용금융"].map(label => h("button", { type: "button", "aria-pressed": offer === label, onClick: () => setOffer(label) }, label, label))),
          offerCard(selectedOffer),
        ]),
        h("div", { className: "honey-section honey-footer" }, [
          action("우리WON멤버스", "honey-members", [h("img",{className:"honey-pick-members-image",src:pickArtwork.members,alt:"","aria-hidden":true}), h("div", {}, [h("strong", {}, "우리WON멤버스"), h("small", {}, "WON멤버스의 다양한 서비스를 경험해 보세요.")]), "↗"]),
          action("유니버설뱅킹 해지", "honey-terminate", "유니버설뱅킹 해지"),
        ]),
      ] : tab === "카드" ? cardTab() : tab === "보험" ? insuranceTab() : [
        h("section", { className: "honey-section" }, [
          h("h2", {}, tab),
          productCards.some(item => item.group === tab)
            ? h("div", { className: "honey-products" }, productCards.filter(item => item.group === tab).map(product))
            : offerCard(groupOffers[tab]),
        ]),
      ]),
      usageSheet(),
      noticeDialog(),
    ]);
  };
}

return createHoneyPick;
}

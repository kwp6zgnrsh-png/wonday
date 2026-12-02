/* eslint-disable */
import { cloneElement, isValidElement } from "react";
export function createFactory(window) {

const providers = [
  { id: "agriwork", name: ["도농인력중개플랫폼", "Agriwork"], url: "https://www.agriwork.kr/front/main/index.do" },
  { id: "saramin", name: ["사람인", "Saramin"], url: "https://www.saramin.co.kr/" },
  { id: "wanted", name: ["원티드", "Wanted"], url: "https://www.wanted.co.kr/wdlist" },
  { id: "incruit", name: ["인크루트", "Incruit"], url: "https://job.incruit.com/" },
];

const options = {
  region: { label: ["지역", "Region"], values: { gyeonggi: ["경기", "Gyeonggi"], seoul: ["서울", "Seoul"], chungnam: ["충남", "South Chungcheong"], ulsan: ["울산", "Ulsan"] } },
  role: { label: ["직무", "Role"], values: { farm: ["농업", "Agriculture"], office: ["사무", "Office support"], marketing: ["마케팅", "Marketing"], food: ["조리", "Food service"], production: ["생산", "Manufacturing"] } },
  employment: { label: ["고용형태", "Employment"], values: { seasonal: ["계절근로", "Seasonal"], fullTime: ["정규직", "Full-time"], contract: ["계약직", "Contract"], freelance: ["프리랜서", "Freelance"], fullOrPart: ["정규직·아르바이트", "Full-time or part-time"] } },
  experience: { label: ["경력", "Experience"], values: { entry: ["신입", "Entry level"], experienced: ["경력", "Experienced"] } },
  education: { label: ["학력", "Education"], values: { any: ["학력무관", "No requirement"], highSchool: ["고졸 이상", "High school or above"] } },
};

const filtersByProvider = {
  all: ["region"],
  agriwork: ["region", "employment"],
  saramin: ["region", "role", "employment"],
  wanted: ["region", "role", "experience"],
  incruit: ["region", "role", "experience", "education"],
};

const sampleListings = [
  { id: "growth", source: "wanted", company: ["코인원(coinone)","Coinone"], title: ["그로스 마케터(프로모션)","Growth marketer (Promotions)"], location: ["서울 영등포구","Yeongdeungpo-gu, Seoul"], region: "seoul", role: "marketing", employment: "fullTime", experience: "experienced", education: "any" },
  { id: "campaign", source: "wanted", company: ["코인원(coinone)","Coinone"], title: ["퍼포먼스 마케팅(3년이상)","Performance marketing (3+ years)"], location: ["서울 영등포구","Yeongdeungpo-gu, Seoul"], region: "seoul", role: "marketing", employment: "fullTime", experience: "experienced", education: "any" },
  { id: "harvest", source: "agriwork", title: ["제철 농산물 수확 보조", "Seasonal produce harvest assistant"], region: "gyeonggi", role: "farm", employment: "seasonal", experience: "entry", education: "any" },
  { id: "packing", source: "agriwork", title: ["농산물 선별·포장", "Produce sorting and packing"], region: "chungnam", role: "farm", employment: "seasonal", experience: "entry", education: "any" },
  { id: "office", source: "saramin", company: ["인카금융서비스(주)","Incar Financial Service"], title: ["[인카린치핀] 무료 DB에 속지 마세요. 지인영업X·체계적교…","[Incar Linchpin] No personal-network sales · structured tra…"], location: ["서울 송파구","Songpa-gu, Seoul"], region: "seoul", role: "office", employment: "freelance", experience: "entry", education: "highSchool" },
  { id: "assembly", source: "saramin", company: ["온누리 테크","Onnuri Tech"], title: ["소형 부품 반자동화 포장 울산경주 통근차량운영중 추가인…","Semi-automated small-parts packaging · Ulsan–Gyeongju shuttle…"], location: ["울산 울주군","Ulju-gun, Ulsan"], region: "ulsan", role: "production", employment: "fullOrPart", experience: "entry", education: "any" },
  { id: "cook", source: "incruit", company: ["한국폴리텍대학 광명융합기술교육원","Korea Polytechnics Gwangmyeong Convergence Technology Institute"], title: ["조리사 신입/경력 채용","Cook (entry-level or experienced)"], location: ["경기 광명시","Gwangmyeong, Gyeonggi"], region: "gyeonggi", role: "food", employment: "fullTime", experience: "entry", education: "highSchool" },
  { id: "equipment", source: "incruit", company: ["노아테크","Noah Tech"], title: ["변압기생산 (주간350만/초보가능/기숙사)","Transformer production (day shift, KRW 3.5M, beginners welcome, dormitory)"], location: ["충남 천안시 서북구 · 충북 제천시 · 충북 증평군","Seobuk-gu, Cheonan · Jecheon · Jeungpyeong"], region: "chungnam", role: "production", employment: "contract", experience: "experienced", education: "any" },
];

function createGlobalJobsScreen(element, useState) {
  const h = (tag, props, children, key) => {
    const content = children === undefined ? props?.children : children;
    const keyed = Array.isArray(content) ? content.flat(Infinity).map((child, index) => isValidElement(child) && child.key === null ? cloneElement(child, { key: index }) : child) : content;
    return element(tag, { ...props, children: keyed }, key);
  };

  return function GlobalJobsScreen({ korean, onBack }) {
    const [providerId, setProviderId] = useState("all");
    const [filters, setFilters] = useState({});
    const locale = korean ? 0 : 1;
    const title = korean ? "외국인 구인/구직 정보 조회" : "Job Search for International Residents";
    const filterNames = filtersByProvider[providerId];
    const visibleProviders = providers.filter(provider => providerId === "all" || providerId === provider.id);
    const listings = sampleListings.filter(job =>
      visibleProviders.some(provider => provider.id === job.source) &&
      filterNames.every(name => !filters[name] || job[name] === filters[name])
    );

    function chooseProvider(nextProvider) {
      setProviderId(nextProvider);
      setFilters(current => ({ region: current.region }));
    }

    return h("section", { className: "won-job-screen", lang: korean ? "ko" : "en" }, [
      h("header", { className: "won-job-header" }, [
        h("button", { type: "button", onClick: onBack, "aria-label": korean ? "뒤로" : "Back" }, "‹"),
        h("strong", {}, korean ? title : ["Job Search", h("br", {}), "for International Residents"]),
      ]),
      h("main", { className: "won-job-scroll" }, [
        h("div", { className: "won-job-intro" }, [
          h("div", {}, [
            h("h1", {}, title),
            h("p", {}, korean ? "흩어져 있던 외국인 채용정보를 우리WON글로벌에서 한 번에 확인하세요." : "Browse job listings for international residents in one place with Woori WON Global."),
          ]),
          h("div", { className: "won-job-illustration", "aria-hidden": true }, [
            h("span", { className: "won-job-paper" }, ""),
            h("span", { className: "won-job-lens" }, ""),
          ]),
          h("p", { className: "won-job-source-note" }, [
            korean ? "※ 캡처와 예시를 바탕으로 구성한 목록이에요." : "※ Listings are from the reference images or shown as examples.",
            h("br", {}),
            korean ? "최신 공고는 각 플랫폼에서 확인해 주세요." : "Check each platform for current vacancies.",
          ]),
        ]),
        h("nav", { className: "won-job-providers", "aria-label": korean ? "채용 플랫폼" : "Recruitment platforms" },
          [{ id: "all", name: ["전체", "All"] }, ...providers].map(provider =>
            h("button", { type: "button", "data-provider": provider.id, "aria-pressed": providerId === provider.id, onClick: () => chooseProvider(provider.id) }, provider.name[locale], provider.id)
          )
        ),
        h("div", { className: "won-job-content" }, [
          h("div", { className: "won-job-filters" }, filterNames.map(name => {
            const option = options[name];
            return h("select", {
              "aria-label": option.label[locale], value: filters[name] || "",
              onChange: event => {
                const value = event.target.value;
                setFilters(current => ({ ...current, [name]: value }));
              },
            }, [
              h("option", { value: "" }, option.label[locale], "all"),
              ...Object.entries(option.values).map(([value, label]) => h("option", { value }, label[locale], value)),
            ], name);
          })),
          h("div", { className: "won-job-results", "aria-live": "polite" }, listings.length ? listings.map(job => {
            const provider = providers.find(item => item.id === job.source);
            return h("article", { className: "won-job-listing", "data-source": job.source }, [
              h("p", { className: "won-job-source" }, provider.name[locale]),
              job.company && h("p", { className: "won-job-company" }, job.company[locale]),
              h("h2", {}, job.title[locale]),
              h("ul", { className: "won-job-tags" },
                [h("li", {}, job.location?.[locale] ?? options.region.values[job.region][locale], "region"),
                  h("li", {}, options.employment.values[job.employment][locale], "employment")]
              ),
            ], job.id);
          }) : h("p", { className: "won-job-empty" }, korean
            ? "선택한 조건에 맞는 예시 공고가 없어요."
            : "No sample listings match these filters.")),
          h("div", { className: "won-job-source-links" }, visibleProviders.map(provider =>
            h("a", { href: provider.url, target: "_blank", rel: "noopener noreferrer" }, provider.name[locale] + " ↗", provider.id)
          )),
        ]),
      ]),
    ]);
  };
}

return createGlobalJobsScreen;
}

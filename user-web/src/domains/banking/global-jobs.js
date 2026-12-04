import searchRegionCsv from "../../../../farm-api/src/main/resources/reference/search-regions.csv?raw";

const districts = searchRegionCsv.trim().split(/\r?\n/).slice(1).map(line => {
  const [provinceCode, code, provinceName, name] = line.split(",");
  return { provinceCode, code, provinceName, name };
});
const provinces = [...new Map(districts.map(district => [district.provinceCode, district.provinceName]))];
const districtByCode = new Map(districts.map(district => [district.code, district]));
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
  role: { label: ["직무", "Role"], values: { farm: ["농업", "Agriculture"], office: ["사무", "Office support"], marketing: ["마케팅", "Marketing"], food: ["조리", "Food service"], production: ["생산", "Manufacturing"], logistics: ["물류·배송", "Logistics / delivery"], sales: ["영업·판매", "Sales / retail"], service: ["서비스·고객상담", "Service / customer support"], it: ["IT·개발", "IT / software"], design: ["디자인", "Design"], construction: ["건설·시설관리", "Construction / facilities"], healthcare: ["의료·돌봄", "Healthcare / care"], education: ["교육", "Education"], finance: ["금융·회계", "Finance / accounting"], research: ["연구·기술", "Research / engineering"] } },
  employment: { label: ["고용형태", "Employment"], values: { seasonal: ["계절근로", "Seasonal"], fullTime: ["정규직", "Full-time"], contract: ["계약직", "Contract"], freelance: ["프리랜서", "Freelance"], fullOrPart: ["정규직·아르바이트", "Full-time or part-time"] } },
  experience: { label: ["경력", "Experience"], values: { entry: ["신입", "Entry level"], experienced: ["경력", "Experienced"] } },
  education: { label: ["학력", "Education"], values: { any: ["학력무관", "No requirement"], highSchool: ["고졸 이상", "High school or above"], associate: ["전문대졸 이상", "Associate degree or above"], bachelor: ["대졸 이상", "Bachelor degree or above"], master: ["석사 이상", "Master degree or above"], doctorate: ["박사", "Doctorate"], graduating: ["졸업예정자 가능", "Graduating students welcome"] } },
};

const filtersByProvider = {
  all: ["region"],
  agriwork: ["region", "employment"],
  saramin: ["region", "role", "employment"],
  wanted: ["region", "role", "experience"],
  incruit: ["region", "role", "experience", "education"],
};

const sampleListings = [
  { id: "growth", regions: [["11", "11560"]], source: "wanted", company: ["코인원(coinone)","Coinone"], title: ["그로스 마케터(프로모션)","Growth marketer (Promotions)"], location: ["서울 영등포구","Yeongdeungpo-gu, Seoul"], region: "seoul", role: "marketing", employment: "fullTime", experience: "experienced", education: "any" },
  { id: "campaign", regions: [["11", "11560"]], source: "wanted", company: ["코인원(coinone)","Coinone"], title: ["퍼포먼스 마케팅(3년이상)","Performance marketing (3+ years)"], location: ["서울 영등포구","Yeongdeungpo-gu, Seoul"], region: "seoul", role: "marketing", employment: "fullTime", experience: "experienced", education: "any" },
  { id: "harvest", regions: [["41", ""]], source: "agriwork", title: ["제철 농산물 수확 보조", "Seasonal produce harvest assistant"], region: "gyeonggi", role: "farm", employment: "seasonal", experience: "entry", education: "any" },
  { id: "packing", regions: [["44", ""]], source: "agriwork", title: ["농산물 선별·포장", "Produce sorting and packing"], region: "chungnam", role: "farm", employment: "seasonal", experience: "entry", education: "any" },
  { id: "office", regions: [["11", "11710"]], source: "saramin", company: ["인카금융서비스(주)","Incar Financial Service"], title: ["[인카린치핀] 무료 DB에 속지 마세요. 지인영업X·체계적교…","[Incar Linchpin] No personal-network sales · structured tra…"], location: ["서울 송파구","Songpa-gu, Seoul"], region: "seoul", role: "office", employment: "freelance", experience: "entry", education: "highSchool" },
  { id: "assembly", regions: [["31", "31710"]], source: "saramin", company: ["온누리 테크","Onnuri Tech"], title: ["소형 부품 반자동화 포장 울산경주 통근차량운영중 추가인…","Semi-automated small-parts packaging · Ulsan–Gyeongju shuttle…"], location: ["울산 울주군","Ulju-gun, Ulsan"], region: "ulsan", role: "production", employment: "fullOrPart", experience: "entry", education: "any" },
  { id: "cook", regions: [["41", "41210"]], source: "incruit", company: ["한국폴리텍대학 광명융합기술교육원","Korea Polytechnics Gwangmyeong Convergence Technology Institute"], title: ["조리사 신입/경력 채용","Cook (entry-level or experienced)"], location: ["경기 광명시","Gwangmyeong, Gyeonggi"], region: "gyeonggi", role: "food", employment: "fullTime", experience: "entry", education: "highSchool" },
  { id: "equipment", regions: [["44", "44133"], ["43", "43150"], ["43", "43745"]], source: "incruit", company: ["노아테크","Noah Tech"], title: ["변압기생산 (주간350만/초보가능/기숙사)","Transformer production (day shift, KRW 3.5M, beginners welcome, dormitory)"], location: ["충남 천안시 서북구 · 충북 제천시 · 충북 증평군","Seobuk-gu, Cheonan · Jecheon · Jeungpyeong"], region: "chungnam", role: "production", employment: "contract", experience: "experienced", education: "any" },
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
    const selectedDistrict = districtByCode.get(filters.district);
    const selectedProvinceName = provinces.find(([code]) => code === filters.province)?.[1];
    const regionLabel = selectedDistrict?.name || selectedProvinceName || (korean ? "지역" : "Region");
    const listings = sampleListings.filter(job =>
      job.regions.some(([province, district]) =>
        (!filters.province || province === filters.province) &&
        (!selectedDistrict || district === selectedDistrict.code ||
          districtByCode.get(district)?.name.startsWith(selectedDistrict.name + " "))
      ) &&
      visibleProviders.some(provider => provider.id === job.source) &&
      filterNames.every(name => name === "region" || !filters[name] || job[name] === filters[name])
    );

    function chooseProvider(nextProvider, event) {
      event.currentTarget.closest(".won-job-screen").querySelectorAll(".won-job-filters details[open]").forEach(picker => {
        picker.open = false;
      });
      setProviderId(nextProvider);
      setFilters(current => ({ province: current.province, district: current.district }));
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

        ]),
        h("nav", { className: "won-job-providers", "aria-label": korean ? "채용 플랫폼" : "Recruitment platforms" },
          [{ id: "all", name: ["전체", "All"] }, ...providers].map(provider =>
            h("button", { type: "button", "data-provider": provider.id, "aria-pressed": providerId === provider.id, onClick: event => chooseProvider(provider.id, event) }, provider.name[locale], provider.id)
          )
        ),
        h("div", { className: "won-job-content" }, [
          h("div", { className: "won-job-filters", "data-filter-count": filterNames.length, onPointerDown: event => { const control = event.target.closest("select, summary"); if (control) control.focus({ preventScroll: true }); } }, filterNames.map(name => {
            if (name === "region") return h("details", {
              className: "won-job-region",
              onToggle: event => {
                const picker = event.currentTarget;
                if (!picker.open) return;
                picker.parentElement.querySelectorAll("details[open]").forEach(other => {
                  if (other !== picker) other.open = false;
                });
              },
            }, [
              h("summary", { title: regionLabel }, [
                h("span", {}, regionLabel), h("span", { className: "won-job-region-chevron", "aria-hidden": true }),
              ]),
              h("div", { className: "won-job-region-panel" }, [
                h("label", {}, [
                  h("span", {}, korean ? "시·도 선택" : "Select province / city"),
                  h("select", {
                    "aria-label": korean ? "시·도 선택" : "Select province / city",
                    value: filters.province || "",
                    onChange: event => {
                      const province = event.target.value;
                      setFilters(current => ({ ...current, province, district: "" }));
                    },
                  }, [
                    h("option", { value: "" }, korean ? "전국" : "All regions", "all"),
                    ...provinces.map(([code, name]) => h("option", { value: code }, name, code)),
                  ]),
                ]),
                h("label", {}, [
                  h("span", {}, korean ? "시·군·구 선택" : "Select city / district"),
                  h("select", {
                    "aria-label": korean ? "시·군·구 선택" : "Select city / district",
                    disabled: !filters.province,
                    value: filters.district || "",
                    onChange: event => {
                      const district = event.target.value;
                      setFilters(current => ({ ...current, district }));
                      const picker = event.currentTarget.closest("details");
                      picker.open = false;
                      picker.querySelector("summary").focus({ preventScroll: true });
                    },
                  }, [
                    h("option", { value: "" }, korean ? "시·군·구 전체" : "All cities / districts", "all"),
                    ...districts.filter(district => district.provinceCode === filters.province)
                      .map(district => h("option", { value: district.code }, district.name, district.code)),
                  ]),
                ]),
              ]),
            ], name);
            const option = options[name];
            const choices = [["", option.label], ...Object.entries(option.values)];
            return h("details", { className: "won-job-filter", onToggle: event => {
              const picker = event.currentTarget;
              if (!picker.open) return;
              picker.parentElement.querySelectorAll("details[open]").forEach(other => {
                if (other !== picker) other.open = false;
              });
            } }, [
              h("summary", { "aria-label": option.label[locale] }, [
                h("span", {}, option.values[filters[name]]?.[locale] || option.label[locale]),
                h("span", { className: "won-job-region-chevron", "aria-hidden": true }),
              ]),
              h("div", { className: "won-job-filter-options", role: "group", "aria-label": option.label[locale] },
                choices.map(([value, label]) => h("button", {
                  type: "button", "aria-pressed": (filters[name] || "") === value,
                  onClick: event => {
                    setFilters(current => ({ ...current, [name]: value }));
                    const picker = event.currentTarget.closest("details");
                    picker.open = false;
                    picker.querySelector("summary").focus({ preventScroll: true });
                  },
                }, label[locale], value))
              ),
            ], name);
          })),
          h("p", { className: "won-job-example-note" }, korean ? "예시 공고입니다. 상세 링크가 없으면 해당 플랫폼 또는 도농 홈으로 이동합니다." : "Sample listings. Without a listing link, open the platform or Agriwork home."),
          h("div", { className: "won-job-results", "aria-live": "polite" }, listings.length ? listings.map(job => {
            const provider = providers.find(item => item.id === job.source);
            const internalFarm = job.source === "agriwork" && !job.url;
            return h(internalFarm ? "button" : "a", {
              className: "won-job-listing", "data-source": job.source,
              ...(internalFarm ? {
                type: "button",
                onClick: () => window.parent.postMessage({ type: "wonday:open-farm" }, window.location.origin),
              } : { href: job.url || provider.url, target: "_blank", rel: "noopener noreferrer" }),
              "aria-label": job.title[locale] + " · " + provider.name[locale] + (job.url ? (korean ? " 공고 상세 열기" : " — Open listing") : internalFarm ? (korean ? " 도농 홈으로 이동" : " — Open Agriwork home") : (korean ? " 플랫폼으로 이동" : " — Open platform")),
            }, [
              h("p", { className: "won-job-source" }, provider.name[locale]),
              job.company && h("p", { className: "won-job-company" }, job.company[locale]),
              h("h2", {}, job.title[locale]),
              h("span", { className: "won-job-destination" }, job.url ? (korean ? "공고 상세 보기 ↗" : "View listing ↗") : internalFarm ? (korean ? "도농 홈으로 이동 →" : "Open Agriwork home →") : (korean ? provider.name[locale] + " 플랫폼으로 이동 ↗" : "Open " + provider.name[locale] + " platform ↗")),
              h("ul", { className: "won-job-tags" },
                [h("li", {}, job.location?.[locale] ?? options.region.values[job.region][locale], "region"),
                  h("li", {}, options.employment.values[job.employment][locale], "employment")]
              ),
            ], job.id);
          }) : h("p", { className: "won-job-empty" }, korean
            ? "선택한 조건에 맞는 예시 공고가 없어요."
            : "No sample listings match these filters.")),
          h("div", { className: "won-job-source-links" }, visibleProviders.map(provider =>
            provider.id === "agriwork"
              ? h("button", {
                type: "button",
                onClick: () => window.parent.postMessage({ type: "wonday:open-farm" }, window.location.origin),
              }, provider.name[locale] + " ↗", provider.id)
              : h("a", { href: provider.url, target: "_blank", rel: "noopener noreferrer" }, provider.name[locale] + " ↗", provider.id)
          )),
        ]),
      ]),
    ]);
  };
}

return createGlobalJobsScreen;
}

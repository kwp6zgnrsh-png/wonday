/* eslint-disable */
// Migrated from the deployed onboarding; uses the host application React runtime.
import * as y from "react";
import * as x from "react/jsx-runtime";
import * as b from "react-dom/client";
import { createFactory as honeyFactory } from "./honey-pick.js";
import { createFactory as jobsFactory } from "./global-jobs.js";
export function mountBanking(document, window) {
  const createHoneyPick = honeyFactory(window);
  const createGlobalJobsScreen = jobsFactory(window);
  const location = window.location;
  function Illustration({
    kind: e = `won`
  }) {
    return (0, x.jsxs)(`svg`, {
      className: `illustration illustration-${e}`,
      viewBox: `0 0 320 280`,
      fill: `none`,
      "aria-hidden": `true`,
      children: [(0, x.jsxs)(`defs`, {
        children: [(0, x.jsxs)(`linearGradient`, {
          id: `blue-${e}`,
          x1: `70`,
          y1: `40`,
          x2: `230`,
          y2: `245`,
          gradientUnits: `userSpaceOnUse`,
          children: [(0, x.jsx)(`stop`, {
            stopColor: `#78e3ff`
          }), (0, x.jsx)(`stop`, {
            offset: `.5`,
            stopColor: `#299df4`
          }), (0, x.jsx)(`stop`, {
            offset: `1`,
            stopColor: `#2255dc`
          })]
        }), (0, x.jsxs)(`linearGradient`, {
          id: `pearl-${e}`,
          x1: `60`,
          y1: `50`,
          x2: `230`,
          y2: `240`,
          gradientUnits: `userSpaceOnUse`,
          children: [(0, x.jsx)(`stop`, {
            stopColor: `white`
          }), (0, x.jsx)(`stop`, {
            offset: `.55`,
            stopColor: `#f0f8ff`
          }), (0, x.jsx)(`stop`, {
            offset: `1`,
            stopColor: `#b6d1ed`
          })]
        }), (0, x.jsx)(`filter`, {
          id: `shadow-${e}`,
          x: `-50%`,
          y: `-50%`,
          width: `200%`,
          height: `200%`,
          children: (0, x.jsx)(`feDropShadow`, {
            dx: `0`,
            dy: `14`,
            stdDeviation: `12`,
            floodColor: `#2c68b5`,
            floodOpacity: `.18`
          })
        })]
      }), (0, x.jsx)(`ellipse`, {
        cx: `160`,
        cy: `242`,
        rx: `88`,
        ry: `12`,
        fill: `#94c4ee`,
        opacity: `.12`
      }), (0, x.jsx)(`circle`, {
        cx: `57`,
        cy: `98`,
        r: `7`,
        fill: `#bdefff`
      }), (0, x.jsx)(`circle`, {
        cx: `263`,
        cy: `188`,
        r: `5`,
        fill: `#82b8f6`
      }), e === `won` && (0, x.jsxs)(`g`, {
        filter: `url(#shadow-${e})`,
        children: [(0, x.jsx)(`rect`, {
          x: `79`,
          y: `55`,
          width: `166`,
          height: `166`,
          rx: `47`,
          transform: `rotate(-18 162 138)`,
          fill: `url(#pearl-${e})`,
          stroke: `white`,
          strokeWidth: `5`
        }), (0, x.jsx)(`rect`, {
          x: `93`,
          y: `66`,
          width: `138`,
          height: `138`,
          rx: `36`,
          transform: `rotate(15 162 135)`,
          stroke: `#88bdec`,
          strokeWidth: `3`
        }), (0, x.jsx)(`circle`, {
          cx: `161`,
          cy: `137`,
          r: `51`,
          fill: `url(#blue-${e})`
        }), (0, x.jsx)(`path`, {
          d: `M115 148Q161 93 207 148Q161 127 115 148`,
          fill: `white`
        })]
      }), e === `message` && (0, x.jsxs)(`g`, {
        filter: `url(#shadow-${e})`,
        children: [(0, x.jsx)(`path`, {
          d: `M251 125c0 50-38 87-88 87l-42 26 7-31c-38-13-62-42-62-82 0-49 41-84 93-84s92 35 92 84Z`,
          fill: `url(#blue-${e})`
        }), (0, x.jsx)(`rect`, {
          x: `104`,
          y: `89`,
          width: `112`,
          height: `73`,
          rx: `24`,
          fill: `white`
        }), (0, x.jsx)(`path`, {
          d: `m183 157 15 19-1-28`,
          fill: `white`
        }), [132, 160, 188].map(e => (0, x.jsx)(`circle`, {
          cx: e,
          cy: `126`,
          r: `6`,
          fill: `#65a9f5`
        }, e)), (0, x.jsx)(`circle`, {
          cx: `214`,
          cy: `83`,
          r: `15`,
          fill: `#ffb197`
        })]
      }), e === `id` && (0, x.jsxs)(`g`, {
        filter: `url(#shadow-${e})`,
        transform: `rotate(-9 160 140)`,
        children: [(0, x.jsx)(`rect`, {
          x: `54`,
          y: `70`,
          width: `214`,
          height: `143`,
          rx: `22`,
          fill: `url(#pearl-${e})`,
          stroke: `white`,
          strokeWidth: `3`
        }), (0, x.jsx)(`rect`, {
          x: `74`,
          y: `96`,
          width: `66`,
          height: `87`,
          rx: `12`,
          fill: `#daedff`
        }), (0, x.jsx)(`circle`, {
          cx: `107`,
          cy: `122`,
          r: `15`,
          fill: `#74adf6`
        }), (0, x.jsx)(`path`, {
          d: `M82 175c0-40 50-40 50 0`,
          fill: `#74adf6`
        }), (0, x.jsx)(`path`, {
          d: `M160 111h79m-79 24h55m-55 25h67`,
          stroke: `#92b6d8`,
          strokeWidth: `8`,
          strokeLinecap: `round`
        }), (0, x.jsx)(`circle`, {
          cx: `246`,
          cy: `197`,
          r: `32`,
          fill: `url(#blue-${e})`
        }), (0, x.jsx)(`path`, {
          d: `m232 198 10 10 20-23`,
          stroke: `white`,
          strokeWidth: `6`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        })]
      }), e === `shield` && (0, x.jsxs)(`g`, {
        filter: `url(#shadow-${e})`,
        children: [(0, x.jsx)(`path`, {
          d: `m160 39 84 33v66c0 49-36 82-84 107-48-25-84-58-84-107V72Z`,
          fill: `url(#blue-${e})`,
          stroke: `#a1dcff`,
          strokeWidth: `5`
        }), (0, x.jsx)(`path`, {
          d: `m160 60 64 25v52c0 36-26 64-64 86-38-22-64-50-64-86V85Z`,
          stroke: `white`,
          strokeOpacity: `.5`,
          strokeWidth: `2`
        }), (0, x.jsx)(`rect`, {
          x: `130`,
          y: `119`,
          width: `60`,
          height: `51`,
          rx: `12`,
          fill: `white`
        }), (0, x.jsx)(`path`, {
          d: `M143 118v-15a17 17 0 0 1 34 0v15`,
          stroke: `white`,
          strokeWidth: `9`
        }), (0, x.jsx)(`circle`, {
          cx: `160`,
          cy: `141`,
          r: `6`,
          fill: `#4c9cec`
        }), (0, x.jsx)(`path`, {
          d: `M160 144v10`,
          stroke: `#4c9cec`,
          strokeWidth: `5`,
          strokeLinecap: `round`
        })]
      }), e === `success` && (0, x.jsxs)(`g`, {
        filter: `url(#shadow-${e})`,
        children: [(0, x.jsx)(`circle`, {
          cx: `160`,
          cy: `137`,
          r: `77`,
          fill: `url(#blue-${e})`
        }), (0, x.jsx)(`path`, {
          d: `m125 138 24 24 48-52`,
          stroke: `white`,
          strokeWidth: `13`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        }), (0, x.jsx)(`path`, {
          d: `m61 45 8 16m186-4-9 13M260 111l15-4`,
          stroke: `#85c6fb`,
          strokeWidth: `5`,
          strokeLinecap: `round`
        }), (0, x.jsx)(`circle`, {
          cx: `76`,
          cy: `208`,
          r: `7`,
          fill: `#ffd16e`
        })]
      }), e === `face` && (0, x.jsxs)(`g`, {
        children: [(0, x.jsx)(`circle`, {
          cx: `160`,
          cy: `137`,
          r: `90`,
          fill: `#eaf5ff`
        }), (0, x.jsx)(`path`, {
          d: `M119 92H99v20m102-20h20v20m-122 51v20h20m102-20v20h-20`,
          stroke: `#589cf0`,
          strokeWidth: `6`,
          strokeLinecap: `round`
        }), (0, x.jsx)(`path`, {
          d: `M137 120v11m46-11v11m-27-4v20h10m-30 13q24 22 48 0`,
          stroke: `#4b6a8d`,
          strokeWidth: `5`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        })]
      })]
    });
  }
  var ee = [{
    id: `salary-1`,
    date: `2026.11.26`,
    time: `17:10`,
    sender: `이온농장`,
    enSender: `Lee On Farm`,
    job: `사과 수확`,
    enJob: `Apple harvesting`,
    amount: 12e4,
    account: `1002-•••-••1899`
  }, {
    id: `salary-2`,
    date: `2026.11.25`,
    time: `17:05`,
    sender: `진위 딸기농장`,
    enSender: `Jinwi Strawberry Farm`,
    job: `딸기 수확`,
    enJob: `Strawberry harvesting`,
    amount: 11e4,
    account: `1002-•••-••1899`
  }, {
    id: `salary-3`,
    date: `2026.11.23`,
    time: `17:20`,
    sender: `이온농장`,
    enSender: `Lee On Farm`,
    job: `사과 선별`,
    enJob: `Apple sorting`,
    amount: 12e4,
    account: `1002-•••-••1899`
  }];
  function TransferHistory({
    english: e = !1,
    onClose: t
  }) {
    let [n, r] = (0, y.useState)(null);
    return (0, x.jsxs)(`div`, {
      className: `salary-history`,
      lang: e ? `en` : `ko`,
      children: [(0, x.jsxs)(`header`, {
        children: [(0, x.jsx)(`button`, {
          "aria-label": e ? `Back` : `뒤로`,
          onClick: () => n ? r(null) : t(),
          children: `‹`
        }), (0, x.jsx)(`h1`, {
          children: n ? e ? `Transfer Details` : `이체 상세 내역` : e ? `Transfer History` : `이체 내역 확인`
        })]
      }), (0, x.jsxs)(`main`, {
        children: [(0, x.jsx)(`p`, {
          className: `salary-history-demo`,
          children: e ? `Sample salary transfers · No bank connection` : `급여 이체 예시 · 실제 은행 조회 내역이 아니에요`
        }), n ? (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsxs)(`section`, {
            className: `salary-history-receipt`,
            children: [(0, x.jsx)(`span`, {
              className: `salary-history-check`,
              children: `✓`
            }), (0, x.jsx)(`h2`, {
              children: e ? `Salary received` : `급여 수령 완료`
            }), (0, x.jsxs)(`strong`, {
              children: [n.amount.toLocaleString(), e ? ` KRW` : `원`]
            }), (0, x.jsx)(`dl`, {
              children: [[e ? `Sender` : `보낸 분`, e ? n.enSender : n.sender], [e ? `Work` : `근무 내용`, e ? n.enJob : n.job], [e ? `Work date` : `근무일`, n.date], [e ? `Transfer time` : `이체 일시`, `${n.date} ${n.time}`], [e ? `Receiving account` : `급여 수령 계좌`, n.account], [e ? `Status` : `처리 상태`, e ? `Completed (sample)` : `완료 (예시)`]].map(([e, t]) => (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`dt`, {
                  children: e
                }), (0, x.jsx)(`dd`, {
                  children: t
                })]
              }, e))
            })]
          }), (0, x.jsx)(`button`, {
            className: `salary-history-confirm`,
            onClick: () => r(null),
            children: e ? `Back to history` : `이체 내역으로`
          })]
        }) : (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsxs)(`section`, {
            className: `salary-history-summary`,
            children: [(0, x.jsx)(`span`, {
              children: e ? `Salary received` : `받은 급여`
            }), (0, x.jsxs)(`strong`, {
              children: [`350,000`, e ? ` KRW` : `원`]
            }), (0, x.jsxs)(`small`, {
              children: [`2026.11.01 – 2026.11.30 · `, e ? `3 transfers` : `3건`]
            })]
          }), (0, x.jsx)(`div`, {
            className: `salary-history-label`,
            children: e ? `Salary transfer history` : `급여 이체 내역`
          }), (0, x.jsx)(`div`, {
            className: `salary-history-list`,
            children: ee.map(t => (0, x.jsxs)(`button`, {
              onClick: () => r(t),
              children: [(0, x.jsxs)(`small`, {
                children: [t.date, ` · `, t.time]
              }), (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`strong`, {
                  children: e ? t.enSender : t.sender
                }), (0, x.jsxs)(`b`, {
                  children: [`+`, t.amount.toLocaleString(), e ? ` KRW` : `원`]
                })]
              }), (0, x.jsxs)(`p`, {
                children: [e ? t.enJob : t.job, ` · `, e ? `Salary` : `급여`, (0, x.jsx)(`span`, {
                  children: `›`
                })]
              })]
            }, t.id))
          })]
        })]
      })]
    });
  }
  var C = new URL(`./woori-financial-symbol-bZAUehy1.ico`, import.meta.url).href,
    w = [[`편의서비스`, `check`, [`우리 WON데이 보험`, `우리WON모바일`, `우리WON지갑`, `모바일 신분증`, `투더문 공연예매`, `모바일 차용증`, `WON하는 부동산`, `세금돌려받기`, `전월세 AI지킴이`, `상가오피스 AI지킴이`, `부동산매매 AI진단기`, `부동산 AI가이드`, `WON 아르떼 갤러리`, `우리WON페이`, `우리제로페이`, `실손24`]], [`이체/출금`, `transfer`, [`즉시/예약이체`, `다건이체`, `자동이체 등록/관리`, `이체내역조회`, `이체관리`, `더치페이`, `ATM/영업점 출금`, `착오송금반환`]], [`계좌조회/관리`, `account`, [`전체계좌조회`, `해지계좌조회`, `계좌통합관리서비스`, `대출관리`, `퇴직연금관리`, `청약관리`, `휴면예금/보험금 찾기`, `연금 수급계좌 변경`, `오픈뱅킹관리`, `마이데이터관리`]], [`외화/해외`, `globe`, [`환전주머니`, `위비트래블`, `해외송금`, `외화서비스 모두보기`, `해외계좌 사전개설`]], [`공과금/세금`, `bill`, [`공과금/세금 납부`, `공과금/세금 납부내역 조회`, `자동납부 등록/조회`, `대학등록금 납부/조회`, `법원비용 납부/조회`]], [`상품`, `account`, [`입출금/예금/적금`, `대출`, `퇴직연금`, `청약`, `펀드`, `신탁`, `ISA`, `외화상품`, `골드/실버`, `보험`, `개인사업자`, `노란우산`, `우리금융그룹`]], [`카드`, `card`, [`우리카드 둘러보기`, `우리카드 이용내역/관리`, `대학학생증카드 발급`, `삼성카드 둘러보기`]], [`혜택`, `gift`, [`이벤트`, `WON PLAY`, `꿀머니 무료 적립`, `쿠폰함`, `e스포츠관`, `우리 아이`, `우리 틴틴`, `스무살 우리`, `우리 직장인셀럽`, `우리 원더라이프`, `전담직원 서비스`, `TWO CHAIRS`, `금융바우처`]], [`나눔/포용`, `heart`, [`굿윌스토어 물품 기부`, `AI포용채무진단`, `우리동네 선한가게`, `기부금`]], [`증명서/서류`, `document`, [`증명서/공공서류 발급`, `전자문서지갑`, `우리 위임장 서비스`]], [`영업점/ATM`, `bank`, [`영업점/ATM 찾기`, `자동화기기(ATM) 한도 복원`]], [`금융업무지원`, `document`, [`고객확인등록(KYC)`, `본인확인서(FATCA/CRS)`, `국민주택채권 매입/조회`, `수표조회`]], [`고객지원`, `help`, [`고객센터`, `분실신고`, `보이스피싱 피해예방`, `금융소비자정보`, `수어상담`]]];
  function T({
    kind: e
  }) {
    let t = {
      check: `m6 12 4 4 8-8M12 2l3 2 4 1 1 4 2 3-2 3-1 4-4 1-3 2-3-2-4-1-1-4-2-3 2-3 1-4 4-1z`,
      transfer: `M4 8h16m-4-4 4 4-4 4M20 16H4m4-4-4 4 4 4`,
      account: `M3 6h18v13H3zM3 10h18M6 15h4`,
      globe: `M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20M2 12h20M12 2q-8 10 0 20 8-10 0-20`,
      bill: `M5 3h14v18l-3-2-4 2-4-2-3 2zM8 8h8M8 12h8`,
      card: `M5 3h14v18H5zM9 6v4`,
      gift: `M3 8h18v5H3zM5 13v8h14v-8M12 8v13M12 8C3 8 7 0 12 8c5-8 9 0 0 0`,
      heart: `M12 20 3 11C-1 3 9 1 12 7c3-6 13-4 9 4z`,
      document: `M5 3h10l4 4v14H5zM8 11h8M8 15h6M15 3v5h4`,
      bank: `m2 8 10-6 10 6zM5 10v9m7-9v9m7-9v9M2 22h20`,
      help: `M8 8a4 4 0 1 1 6 3l-2 2v2M12 19h.01`
    };
    return (0, x.jsx)(`svg`, {
      viewBox: `0 0 24 24`,
      fill: `none`,
      stroke: `currentColor`,
      strokeWidth: `1.8`,
      strokeLinecap: `round`,
      strokeLinejoin: `round`,
      "aria-hidden": `true`,
      children: (0, x.jsx)(`path`, {
        d: t[e] || t.document
      })
    });
  }
  const bankMenuIcons = {
    "settings": [["path", {
      "d": "M10 3.8c.8-1.6 3.2-1.6 4 0l1.1 1.8c.4.6 1 .9 1.7.9l2.1.1c1.8.1 3 2.1 2.1 3.7l-1 1.8a2 2 0 0 0 0 1.8l1 1.8c.9 1.6-.3 3.6-2.1 3.7l-2.1.1c-.7 0-1.3.3-1.7.9L14 22c-.8 1.3-3.2 1.3-4 0l-1.1-1.6c-.4-.6-1-.9-1.7-.9l-2.1-.1c-1.8-.1-3-2.1-2.1-3.7l1-1.8a2 2 0 0 0 0-1.8l-1-1.8c-.9-1.6.3-3.6 2.1-3.7l2.1-.1c.7 0 1.3-.3 1.7-.9z",
      "fill": "none",
      "stroke": "currentColor",
      "strokeWidth": 1.9,
      "strokeLinejoin": "round",
      "transform": "translate(1 0) scale(.92)"
    }], ["circle", {
      "cx": 12,
      "cy": 12,
      "r": 3.15,
      "fill": "none",
      "stroke": "currentColor",
      "strokeWidth": 1.8
    }]],
    "security": [["path", {
      "d": "M12 1.6 21 5v7c0 4.9-3.4 8.2-9 10.5C6.4 20.2 3 16.9 3 12V5z",
      "fill": "#258aef"
    }], ["path", {
      "d": "M14.1 10a2.1 2.1 0 1 0-3.1 1.85v2.75a1 1 0 0 0 2 0v-2.75A2.1 2.1 0 0 0 14.1 10Z",
      "fill": "#fff"
    }]],
    "certificate": [["rect", {
      "x": 3,
      "y": 2,
      "width": 15,
      "height": 18,
      "rx": 3.7,
      "fill": "#4cc5d9"
    }], ["path", {
      "d": "M6 6h8M6 9h4",
      "stroke": "#bdf3f9",
      "strokeWidth": 1.6,
      "strokeLinecap": "round"
    }], ["path", {
      "d": "m13 16-1 7 3-1 3 1-1-7",
      "fill": "#157d94"
    }], ["circle", {
      "cx": 15.5,
      "cy": 15,
      "r": 4.7,
      "fill": "#1a8da4"
    }], ["path", {
      "d": "m15.5 12.5.75 1.42 1.6.24-1.15 1.12.27 1.59-1.47-.75-1.47.75.27-1.59-1.15-1.12 1.6-.24z",
      "fill": "#fff"
    }]],
    "exchange": [["rect", {
      "x": 7,
      "y": 2,
      "width": 10,
      "height": 4,
      "rx": 1.2,
      "fill": "#927ed8"
    }], ["path", {
      "d": "M7 6.5h10l2.4 3.4a8 8 0 0 1 1.6 4.8v3.9a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3v-3.9a8 8 0 0 1 1.6-4.8z",
      "fill": "#927ed8"
    }], ["path", {
      "d": "M8 6.5h8",
      "stroke": "#b7a9eb",
      "strokeWidth": 1.4,
      "strokeLinecap": "round"
    }], ["path", {
      "d": "M12 10v7m2-5.6h-2.9a1 1 0 0 0 0 2h1.8a1 1 0 1 1 0 2H10",
      "fill": "none",
      "stroke": "#fff",
      "strokeWidth": 1.25,
      "strokeLinecap": "round"
    }]],
    "advisor": [["circle", {
      "cx": 12,
      "cy": 12,
      "r": 10.5,
      "fill": "#8ea5c7"
    }], ["circle", {
      "cx": 12,
      "cy": 8.6,
      "r": 3,
      "fill": "#fff"
    }], ["ellipse", {
      "cx": 12,
      "cy": 15.4,
      "rx": 4.7,
      "ry": 2.1,
      "fill": "#fff"
    }]],
    "id": [["rect", {
      "x": 9,
      "y": 2,
      "width": 11,
      "height": 20,
      "rx": 2.6,
      "fill": "#45a1e8",
      "transform": "rotate(15 15 12)"
    }], ["rect", {
      "x": 10.2,
      "y": 3.3,
      "width": 8.2,
      "height": 17,
      "rx": 1.8,
      "fill": "#ddecff",
      "transform": "rotate(15 15 12)"
    }], ["rect", {
      "x": 2,
      "y": 8,
      "width": 13.3,
      "height": 9.5,
      "rx": 1.3,
      "fill": "#9bd4fb",
      "transform": "rotate(-14 9 12)"
    }], ["circle", {
      "cx": 10.5,
      "cy": 11.1,
      "r": 1.55,
      "fill": "#4a9ddd"
    }], ["path", {
      "d": "M8.1 14.7a2.55 2.55 0 0 1 5 0M4.4 12h1.6m-1.6 1.8H6",
      "fill": "none",
      "stroke": "#4a9ddd",
      "strokeWidth": 1,
      "strokeLinecap": "round"
    }]],
    "honey": [["path", {
      "d": "m11 1 8.3 4.1 3.4 7.2-4.1 8.2-8 2.5-7.5-4.5L1 10.1l4.3-6.7z",
      "fill": "#a97437"
    }], ["path", {
      "d": "m10.8 1.4 8 3.9 3.2 7.2-4.3 7.3-7.2 2.1-6.9-4L1.9 10l4-6.1z",
      "fill": "#ffe5a7"
    }], ["path", {
      "d": "m10.8 3.5 6.6 3.1 2.5 5.8-3.5 5.9-5.8 1.6-5.6-3.1-1.5-6.5 3.2-4.8z",
      "fill": "#eeb456",
      "stroke": "#f8cc75",
      "strokeWidth": 1
    }], ["path", {
      "d": "m9.2 16.4 1.7-8.5h2.4c2.8 0 2.9 4.2-.3 4.2h-2.7",
      "stroke": "#fff7da",
      "strokeWidth": 1.85,
      "strokeLinecap": "round",
      "strokeLinejoin": "round",
      "fill": "none"
    }]]
  };
  function BankMenuArtwork({
    kind
  }) {
    return (0, x.jsx)("svg", {
      viewBox: "0 0 24 24",
      className: "bank-menu-artwork",
      "data-icon": kind,
      "aria-hidden": true,
      children: bankMenuIcons[kind].map(([tag, props], index) => (0, x.jsx)(tag, props, index))
    });
  }
  function BankingMenu({
    name: e,
    onClose: t,
    onLogout: n,
    onSelect: r,
    inert
  }) {
    let [i, a] = (0, y.useState)(``),
      [o, s] = (0, y.useState)(!1),
      [c, l] = (0, y.useState)(w[0][0]),
      [u, d] = (0, y.useState)([`마이데이터관리`]),
      [f, p] = (0, y.useState)(``),
      m = (0, y.useRef)(null),
      h = (0, y.useRef)({}),
      g = (0, y.useRef)({}),
      _ = e => {
        a(``), s(!1), l(e), window.requestAnimationFrame(() => {
          let t = h.current[e],
            n = m.current;
          t && n && n.scrollTo({
            top: t.offsetTop - n.offsetTop,
            behavior: `smooth`
          }), g.current[e]?.scrollIntoView({
            block: `nearest`,
            inline: `center`,
            behavior: `smooth`
          });
        });
      },
      v = e => {
        d(t => [e, ...t.filter(t => t !== e)].slice(0, 4)), e === `우리 WON데이 보험` || e === `이체내역조회` || e === "꿀머니 혜택" ? r(e) : p(e);
      },
      b = w.map(([e, t, n]) => ({
        title: e,
        icon: t,
        items: n.filter(t => !i.trim() || `${e} ${t}`.toLowerCase().includes(i.trim().toLowerCase()))
      })).filter(e => e.items.length);
    return (0, x.jsxs)(`div`, {
      className: `bank-menu-page`,
      inert,
      children: [(0, x.jsxs)(`div`, {
        className: `bank-menu-fixed`,
        children: [(0, x.jsxs)(`header`, {
          className: `bank-menu-header`,
          children: [(0, x.jsx)(`button`, {
            className: `bank-menu-back`,
            "aria-label": `홈으로 돌아가기`,
            onClick: t,
            children: (0, x.jsx)(`svg`, {
              viewBox: `0 0 24 24`,
              children: (0, x.jsx)(`path`, {
                d: `m15 4-8 8 8 8`
              })
            })
          }), (0, x.jsxs)(`strong`, {
            children: [e || `김우리`, `님`]
          }), (0, x.jsx)(`button`, {
            className: `bank-menu-logout`,
            onClick: n,
            children: `로그아웃`
          }), (0, x.jsx)(`button`, {
            className: `bank-menu-settings`,
            "aria-label": `설정`,
            onClick: () => p(`설정`),
            children: (0, x.jsx)(BankMenuArtwork, {
              kind: "settings"
            })
          })]
        }), (0, x.jsxs)(`label`, {
          className: `bank-menu-search`,
          children: [(0, x.jsxs)(`svg`, {
            viewBox: `0 0 24 24`,
            fill: `none`,
            stroke: `currentColor`,
            strokeWidth: `1.7`,
            children: [(0, x.jsx)(`circle`, {
              cx: `10`,
              cy: `10`,
              r: `7`
            }), (0, x.jsx)(`path`, {
              d: `m15 15 6 6`
            })]
          }), (0, x.jsx)(`input`, {
            value: i,
            onChange: e => a(e.target.value),
            placeholder: `메뉴, 상품 등을 검색해 보세요`,
            "aria-label": `전체 서비스 검색`
          }), i && (0, x.jsx)(`button`, {
            onClick: () => a(``),
            "aria-label": `검색어 지우기`,
            children: `×`
          })]
        }), (0, x.jsxs)(`div`, {
          className: `bank-menu-categories ${o ? `expanded` : ``}`,
          children: [(0, x.jsx)(`div`, {
            children: w.map(([e]) => (0, x.jsx)(`button`, {
              ref: t => {
                g.current[e] = t;
              },
              className: c === e ? `active` : ``,
              onClick: () => _(e),
              children: e
            }, e))
          }), (0, x.jsx)(`button`, {
            className: `bank-menu-expand`,
            "aria-label": o ? `분류 접기` : `전체 분류 보기`,
            "aria-expanded": o,
            onClick: () => s(!o),
            children: (0, x.jsx)(`span`, {
              className: `bank-category-triangle`,
              "aria-hidden": `true`
            })
          })]
        })]
      }), (0, x.jsxs)(`div`, {
        className: `bank-menu-content`,
        ref: m,
        onScroll: () => {
          let e = m.current;
          if (!e) return;
          let t = w[0][0];
          for (let [n] of w) {
            let r = h.current[n];
            r && r.offsetTop - e.offsetTop - e.scrollTop <= 32 && (t = n);
          }
          t !== c && (l(t), g.current[t]?.scrollIntoView({
            block: `nearest`,
            inline: `center`
          }));
        },
        children: [!i && (0, x.jsxs)(`section`, {
          className: `bank-menu-intro`,
          children: [(0, x.jsxs)(`div`, {
            className: `bank-menu-recent-heading`,
            children: [(0, x.jsx)(`span`, {
              children: `최근/즐겨찾기`
            }), (0, x.jsx)(`button`, {
              onClick: () => p(`최근/즐겨찾기`),
              children: `더보기 ›`
            })]
          }), (0, x.jsx)(`div`, {
            className: `bank-menu-recent ${u.length === 0 ? `is-empty` : ``}`,
            children: u.map(e => (0, x.jsxs)(`div`, {
              children: [(0, x.jsxs)(`button`, {
                onClick: () => v(e),
                children: [`☆ `, e]
              }), (0, x.jsx)(`button`, {
                "aria-label": `${e} 최근 항목 삭제`,
                onClick: () => d(u.filter(t => t !== e)),
                children: `×`
              })]
            }, e))
          }), (0, x.jsx)(`div`, {
            className: `bank-menu-shortcuts`,
            children: [["security", `인증/보안`], ["certificate", `증명서/서류`], ["exchange", `환전주머니`], ["advisor", `전담직원`]].map(([e, t]) => (0, x.jsxs)(`button`, {
              onClick: () => v(t),
              children: [(0, x.jsx)(BankMenuArtwork, {
                kind: e
              }), (0, x.jsx)(`span`, {
                children: t
              })]
            }, t))
          }), (0, x.jsx)(`div`, {
            className: `bank-menu-featured`,
            children: [["id", `모바일 신분증`, `신분증 필요할 땐, 모바일 신분증으로`, `새로나온`], ["honey", `꿀머니 혜택`, `꿀머니 확인하고, 그룹사 혜택도!`, `자주찾는`]].map(([e, t, n, r]) => (0, x.jsxs)(`button`, {
              className: t === "꿀머니 혜택" ? "bank-menu-honey-link" : undefined,
              onClick: () => v(t),
              children: [(0, x.jsx)(BankMenuArtwork, {
                kind: e
              }), (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`strong`, {
                  children: t
                }), (0, x.jsx)(`p`, {
                  children: n
                })]
              }), (0, x.jsx)(`small`, {
                children: r
              })]
            }, t))
          })]
        }), b.map(({
          title: e,
          icon: t,
          items: n
        }) => (0, x.jsxs)(`section`, {
          className: `bank-menu-section`,
          ref: t => {
            h.current[e] = t;
          },
          children: [(0, x.jsxs)(`h2`, {
            children: [(0, x.jsx)(T, {
              kind: t
            }), e]
          }), (0, x.jsx)(`div`, {
            children: n.map(e => (0, x.jsxs)(`button`, {
              className: e === `우리 WON데이 보험` ? `bank-menu-insurance` : ``,
              onClick: () => v(e),
              children: [e === `우리 WON데이 보험` && (0, x.jsx)(`img`, {
                className: `bank-menu-woori`,
                src: C,
                alt: `우리은행`
              }), (0, x.jsx)(`span`, {
                children: e
              }), e === `우리 WON데이 보험` && (0, x.jsx)(`span`, {
                className: `bank-menu-link`,
                children: `›`
              })]
            }, e))
          })]
        }, e)), !b.length && (0, x.jsxs)(`p`, {
          className: `bank-menu-empty`,
          children: [`검색 결과가 없어요.`, (0, x.jsx)(`br`, {}), `다른 검색어로 찾아보세요.`]
        })]
      }), f && (0, x.jsx)(`div`, {
        className: `bank-service-notice-backdrop`,
        onClick: () => p(``),
        children: (0, x.jsxs)(`section`, {
          className: `bank-service-notice`,
          role: `dialog`,
          "aria-modal": `true`,
          "aria-label": f,
          onClick: e => e.stopPropagation(),
          onKeyDown: e => {
            e.key === `Escape` && p(``);
          },
          children: [(0, x.jsx)(`button`, {
            className: `bank-service-notice-close`,
            "aria-label": `닫기`,
            onClick: () => p(``),
            children: `×`
          }), (0, x.jsx)(`h2`, {
            children: f
          }), (0, x.jsxs)(`p`, {
            children: [e || `김우리`, `님, 로그인된 체험 화면이에요.`, (0, x.jsx)(`br`, {}), `실제 금융 거래는 연결되지 않아요.`]
          }), (0, x.jsx)(`button`, {
            className: `bank-service-notice-confirm`,
            autoFocus: !0,
            onClick: () => p(``),
            children: `확인`
          })]
        })
      }), (0, x.jsx)(`button`, {
        className: `bank-menu-top`,
        "aria-label": `맨 위로`,
        onClick: () => m.current?.scrollTo({
          top: 0,
          behavior: `smooth`
        }),
        children: `↑`
      })]
    });
  }
  function E({
    kind: e
  }) {
    let t = {
      wallet: `M5 7V4h13M4 8h16v13H4zM16 13h4`,
      bell: `M6 17h12l-2-4V8a4 4 0 0 0-8 0v5zM10 21h4`,
      menu: `M4 6h16M4 12h16M4 18h16`,
      home: `m3 11 9-8 9 8v10H3z`,
      chart: `M4 20V4h16v16zM7 15l4-5 3 2 4-5`,
      bag: `M5 6h14v15H5zM9 6V3h6v3M9 10q3 5 6 0`,
      pie: `M11 3a9 9 0 1 0 10 10H11zM15 2v7h7z`,
      gift: `M3 8h18v5H3zM5 13v8h14v-8M12 8v13M12 8C3 8 7 0 12 8c5-8 9 0 0 0`,
      ai: `M7 20 3 22l1-6a9 9 0 1 1 3 4`
    };
    return (0, x.jsxs)(`svg`, {
      viewBox: `0 0 24 24`,
      fill: `none`,
      stroke: `currentColor`,
      strokeWidth: `1.7`,
      strokeLinecap: `round`,
      strokeLinejoin: `round`,
      "aria-hidden": `true`,
      children: [(0, x.jsx)(`path`, {
        d: t[e] || t.wallet
      }), e === `ai` && (0, x.jsx)(`text`, {
        x: `7`,
        y: `15`,
        stroke: `none`,
        fill: `currentColor`,
        fontSize: `8`,
        children: `AI`
      })]
    });
  }
  const bankGroupServices = [["보험", "나를 지켜주는", "든든한 보장", "☂"], ["꿀머니", "우리금융그룹", "통합 포인트", "🪙"], ["캐피탈", "내 자동차", "대출 한도", "🚙"], ["증권", "새로운", "투자의 시작", "↗"], ["저축은행", "나에게", "꼭 맞는 대출", "🐷"], ["카드", "생활 속", "모든 혜택", "💳"]];
  function startBankGroupCarousel(carousel) {
    const viewport = carousel;
    if (!viewport) return;
    const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");
    let visible = false;
    let frame = 0;
    let previous = 0;
    let position = viewport.scrollLeft;
    let resumeAt = 0;
    const observer = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting;
    }, {
      threshold: 0.5
    });
    observer.observe(viewport);
    const holdAfterInteraction = () => {
      resumeAt = Date.now() + 4000;
    };
    viewport.addEventListener("pointerdown", holdAfterInteraction);
    viewport.addEventListener("wheel", holdAfterInteraction, {
      passive: true
    });
    function advance(now) {
      frame = window.requestAnimationFrame(advance);
      const elapsed = previous ? Math.min(now - previous, 32) : 0;
      previous = now;
      if (!visible || document.hidden || reducedMotion.matches || Date.now() < resumeAt || viewport.matches(":hover") || viewport.matches(":focus-within")) return;
      const first = viewport.firstElementChild;
      const repeated = viewport.querySelector("[data-loop-copy]");
      if (!first || !repeated) return;
      const loopWidth = repeated.getBoundingClientRect().left - first.getBoundingClientRect().left;
      if (loopWidth <= 0) return;
      if (Math.abs(viewport.scrollLeft - position) > 1) position = viewport.scrollLeft;
      position = (position + elapsed * 0.032) % loopWidth;
      viewport.scrollLeft = position;
    }
    frame = window.requestAnimationFrame(advance);
    return () => {
      observer.disconnect();
      window.cancelAnimationFrame(frame);
      viewport.removeEventListener("pointerdown", holdAfterInteraction);
      viewport.removeEventListener("wheel", holdAfterInteraction);
    };
  }
  const HoneyPickScreen = createHoneyPick(x.jsx, y);
  function BankingHome({
    name: e,
    account: t,
    onLogout: n
  }) {
    let [r, i] = (0, y.useState)(!1),
      [a, o] = (0, y.useState)(!1),
      [s, c] = (0, y.useState)(!0),
      [d, f] = (0, y.useState)(``),
      [p, m] = (0, y.useState)(`홈`),
      h = (0, y.useRef)(null),
      [g, _] = (0, y.useState)(!1),
      v = e => {
        if (e === "꿀머니") {
          setHoneyOpen(true);
          return;
        }
        e === `전체메뉴` ? _(!0) : f(e);
      },
      [b, S] = (0, y.useState)(!1);
    const groupCarousel = (0, y.useRef)(null);
    const [honeyOpen, setHoneyOpen] = (0, y.useState)(() => new URLSearchParams(location.search).get("view") === "honey");
    const recommendHeading = (0, y.useRef)(null);
    const [homeScrolled, setHomeScrolled] = (0, y.useState)(false);
    (0, y.useEffect)(() => {
      if (b || g) setHomeScrolled(false);
      if (!honeyOpen) return startBankGroupCarousel(groupCarousel.current);
    }, [b, g, honeyOpen]);
    const openRecommendations = () => {
      const heading = recommendHeading.current;
      if (!heading) return;
      heading.focus({
        preventScroll: true
      });
      heading.scrollIntoView({
        block: "start",
        behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "instant" : "smooth"
      });
    };
    const honeyOverlay = honeyOpen && (0, x.jsx)("div", {
      className: "honey-page-overlay",
      children: (0, x.jsx)(HoneyPickScreen, {
        name: e,
        onBack: () => setHoneyOpen(false)
      })
    });
    if (b) return (0, x.jsx)(TransferHistory, {
      onClose: () => S(!1)
    });
    if (g) return (0, x.jsxs)("div", {
      className: "bank-home-page-stack",
      children: [(0, x.jsx)(BankingMenu, {
        name: e,
        inert: honeyOpen,
        onClose: () => _(!1),
        onLogout: n,
        onSelect: selection => {
          if (selection === "꿀머니 혜택") setHoneyOpen(true);else if (selection === "이체내역조회") S(!0);else if (selection === "우리 WON데이 보험") window.parent.postMessage({
            type: "wonday:open-insurance"
          }, window.location.origin);
        }
      }), honeyOverlay]
    });
    return (0, x.jsxs)("div", {
      className: "bank-home-page-stack",
      children: [(0, x.jsxs)(`div`, {
        className: `won-reference-home ${r ? `easy` : ``}`,
        inert: honeyOpen,
        children: [(0, x.jsxs)(`header`, {
          className: `bank-home-header`,
          children: [(0, x.jsxs)(`div`, {
            className: `bank-mode`,
            children: [(0, x.jsx)(`button`, {
              className: r ? `` : `active`,
              onClick: () => i(!1),
              children: `일반홈`
            }), (0, x.jsx)(`button`, {
              className: r ? `active` : ``,
              onClick: () => i(!0),
              children: `쉬운`
            })]
          }), (0, x.jsx)(`div`, {
            className: `bank-header-actions`,
            children: [[`wallet`, `지갑`], [`ai`, `AI 상담`], [`bell`, `알림`], [`menu`, `전체메뉴`]].map(([e, t]) => (0, x.jsxs)(`button`, {
              className: e === `menu` ? `bank-menu-invite` : void 0,
              "aria-label": t,
              onClick: () => v(t),
              children: [(0, x.jsx)(E, {
                kind: e
              }), e === `bell` && (0, x.jsx)(`i`, {})]
            }, e))
          })]
        }), (0, x.jsxs)(`div`, {
          className: `bank-home-scroll`,
          ref: h,
          onScroll: event => setHomeScrolled(event.currentTarget.scrollTop > 64),
          children: [(0, x.jsxs)(`section`, {
            className: `bank-hero`,
            children: [s && (0, x.jsxs)(`div`, {
              className: `bank-promo`,
              children: [(0, x.jsx)(`span`, {
                className: `gift-tile`,
                children: (0, x.jsx)(E, {
                  kind: `gift`
                })
              }), (0, x.jsxs)(`strong`, {
                children: [`바로 받는 간식 총 2만개`, (0, x.jsx)(`br`, {}), `소진되기 전에 응모해요!`]
              }), (0, x.jsx)(`button`, {
                className: `bank-dismiss`,
                "aria-label": `이벤트 안내 닫기`,
                onClick: () => c(!1),
                children: `×`
              })]
            }), (0, x.jsxs)(`div`, {
              className: `bank-scene`,
              "aria-hidden": `true`,
              children: [(0, x.jsx)(`div`, {
                className: `scene-window`
              }), (0, x.jsx)(`div`, {
                className: `scene-lamp`
              }), (0, x.jsx)(`span`, {
                className: `scene-plant`,
                children: `✦`
              }), (0, x.jsxs)(`div`, {
                className: `scene-bear`,
                children: [(0, x.jsx)(`span`, {
                  className: `bear-ear left`
                }), (0, x.jsx)(`span`, {
                  className: `bear-ear right`
                }), (0, x.jsx)(`span`, {
                  className: `bear-face`,
                  children: `• ᴥ •`
                })]
              }), (0, x.jsx)(`div`, {
                className: `scene-friend`,
                children: `•ᴗ•`
              }), (0, x.jsx)(`div`, {
                className: `scene-blanket`
              }), (0, x.jsx)(`span`, {
                className: `scene-ball`,
                children: `◉`
              }), (0, x.jsxs)(`div`, {
                className: `scene-dots`,
                children: [(0, x.jsx)(`b`, {}), (0, x.jsx)(`i`, {}), (0, x.jsx)(`i`, {})]
              })]
            }), (0, x.jsxs)(`div`, {
              className: `bank-scene-controls`,
              children: [(0, x.jsxs)("button", {
                type: "button",
                onClick: () => v("홈 계좌 설정"),
                children: [(0, x.jsx)("svg", {
                  className: "bank-settings-icon",
                  viewBox: "0 0 24 24",
                  "aria-hidden": true,
                  children: (0, x.jsx)("path", {
                    d: "M10 2h4l.65 2.75 1.75 1 2.7-.8 2 3.46-2.05 1.95v2.1l2.05 1.95-2 3.46-2.7-.8-1.75 1L14 22h-4l-.65-2.75-1.75-1-2.7.8-2-3.46 2.05-1.95v-2.1L2.9 9.59l2-3.46 2.7.8 1.75-1L10 2Z M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z",
                    fill: "currentColor",
                    fillRule: "evenodd"
                  })
                }), "홈계좌설정"]
              }), (0, x.jsxs)(`button`, {
                onClick: () => o(!a),
                children: [`잔액숨김 `, (0, x.jsx)(`span`, {
                  className: `bank-switch ${a ? `on` : ``}`
                })]
              })]
            }), (0, x.jsxs)(`section`, {
              className: `bank-balance-card`,
              children: [(0, x.jsxs)(`div`, {
                className: `bank-account-top`,
                children: [(0, x.jsx)(`span`, {
                  className: `bank-account-logo`,
                  children: (0, x.jsx)(`img`, {
                    src: C,
                    alt: `우리은행`
                  })
                }), (0, x.jsxs)(`div`, {
                  children: [(0, x.jsx)(`h2`, {
                    children: `WON 통장`
                  }), (0, x.jsxs)(`p`, {
                    children: [`우리 `, t ? `••••-${t.slice(-4)}` : `1002-•••-••1899`, ` `, (0, x.jsx)(`button`, {
                      className: `bank-account-copy`,
                      "aria-label": `계좌번호 확인`,
                      onClick: () => v(`계좌 정보`),
                      children: (0, x.jsxs)(`svg`, {
                        viewBox: `0 0 24 24`,
                        fill: `none`,
                        stroke: `currentColor`,
                        strokeWidth: `1.8`,
                        "aria-hidden": `true`,
                        children: [(0, x.jsx)(`rect`, {
                          x: `8`,
                          y: `8`,
                          width: `12`,
                          height: `13`,
                          rx: `2`
                        }), (0, x.jsx)(`path`, {
                          d: `M15 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3`
                        })]
                      })
                    })]
                  })]
                }), (0, x.jsx)(`button`, {
                  "aria-label": `계좌 메뉴`,
                  onClick: () => v(`계좌 관리`),
                  children: `⋮`
                })]
              }), (0, x.jsxs)(`div`, {
                className: `bank-money`,
                children: [(0, x.jsx)(`strong`, {
                  children: a ? `금액 숨김` : `1,899원`
                }), (0, x.jsx)(`button`, {
                  onClick: () => v(`이체`),
                  children: `이체`
                })]
              }), (0, x.jsx)(`small`, {
                className: `bank-demo`,
                children: `체험용 계좌 · 예시 잔액`
              }), (0, x.jsx)(`button`, {
                className: `bank-salary`,
                onClick: () => v(`첫 급여 혜택`),
                children: `↪　첫 급여받으면 NpayP 100% 드림`
              })]
            }), (0, x.jsxs)(`button`, {
              className: `bank-transfer-history-shortcut`,
              onClick: () => S(!0),
              children: [`이체 내역 확인 `, (0, x.jsx)(`span`, {
                "aria-hidden": `true`,
                children: `›`
              })]
            }), (0, x.jsx)(`button`, {
              className: `bank-all-accounts`,
              onClick: () => v(`전체계좌보기`),
              children: `전체계좌보기`
            })]
          }), (0, x.jsxs)(`section`, {
            className: `bank-lower`,
            children: [(0, x.jsxs)(`button`, {
              className: `bank-event`,
              onClick: () => v(`이벤트`),
              children: [(0, x.jsxs)(`strong`, {
                children: [`올해의 마지막 카운트다운`, (0, x.jsx)(`br`, {}), `함께할 준비됐나요?`]
              }), (0, x.jsx)(`span`, {
                children: `투더문에서 예매하기`
              }), (0, x.jsxs)(`b`, {
                children: [`COUNTDOWN`, (0, x.jsx)(`br`, {}), `FANTASY`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`small`, {
                  children: `2026 ✦ 2027`
                })]
              })]
            }), (0, x.jsx)(`h2`, {
              ref: recommendHeading,
              tabIndex: -1,
              children: `추천서비스`
            }), (0, x.jsx)(`div`, {
              className: `bank-recommend-carousel`,
              children: [[[`▣`, `우리WON모바일`, `우리은행이 만든 알뜰한 통신`], [`↗`, `환전주머니`, `여행 환전을 손쉽게 준비하기`], [`▰`, `우리WON지갑`, `국민비서 등 유용한 생활 서비스`]], [[`♡`, `우리 365`, `매일 더 가까운 금융`], [`%`, `혜택 모아보기`, `나에게 맞는 혜택을 한눈에`], [`▣`, `ATM 찾기`, `가까운 영업점과 ATM`]]].map((e, t) => (0, x.jsx)(`div`, {
                className: `bank-recommend`,
                children: e.map(([e, t, n]) => (0, x.jsxs)(`button`, {
                  onClick: () => v(t),
                  children: [(0, x.jsx)(`span`, {
                    children: e
                  }), (0, x.jsxs)(`div`, {
                    children: [(0, x.jsx)(`strong`, {
                      children: t
                    }), (0, x.jsx)(`p`, {
                      children: n
                    })]
                  })]
                }, t))
              }, t))
            }), (0, x.jsx)(`h2`, {
              children: `우리금융그룹 서비스`
            }), (0, x.jsx)(`div`, {
              className: `bank-group-carousel`,
              ref: groupCarousel,
              children: [...bankGroupServices, ...bankGroupServices].map(([title, a, b, icon], index) => {
                const copy = index >= bankGroupServices.length;
                return (0, x.jsxs)("button", {
                  onClick: () => v(title),
                  tabIndex: copy ? -1 : undefined,
                  "aria-hidden": copy || undefined,
                  "data-loop-copy": copy ? "" : undefined,
                  children: [(0, x.jsx)("strong", {
                    children: title
                  }), (0, x.jsxs)("p", {
                    children: [a, (0, x.jsx)("br", {}), b]
                  }), (0, x.jsx)("span", {
                    "aria-hidden": true,
                    className: title === "카드" || title === "증권" ? "bank-group-art" : undefined,
                    "data-kind": title === "카드" ? "cards" : title === "증권" ? "securities" : undefined,
                    children: title === "카드" || title === "증권" ? undefined : icon
                  })]
                }, index);
              })
            }), (0, x.jsxs)(`button`, {
              className: `bank-notice`,
              onClick: () => v(`공지사항`),
              children: [(0, x.jsx)(`b`, {
                children: `공지`
              }), ` 우리WON뱅킹 겨울 시즌 아이콘 적용 안내 `, (0, x.jsx)(`span`, {
                children: `›`
              })]
            })]
          })]
        }), !homeScrolled && (0, x.jsxs)("button", {
          className: "bank-scroll-hint",
          type: "button",
          onClick: openRecommendations,
          children: ["아래로 내려 더 보기", (0, x.jsx)("span", {
            "aria-hidden": true,
            children: "↓"
          })]
        }), (0, x.jsx)(`nav`, {
          className: `bank-bottom-nav`,
          children: [[`bag`, `상품`], [`pie`, `자산·소비`], [`home`, `홈`], [`chart`, `주식`], [`gift`, `혜택`]].map(([e, t]) => (0, x.jsxs)(`button`, {
            className: p === t ? `active` : ``,
            onClick: () => {
              m(t), t === `홈` ? h.current?.scrollTo({
                top: 0,
                behavior: `smooth`
              }) : v(t);
            },
            children: [(0, x.jsx)(E, {
              kind: e
            }), (0, x.jsx)(`span`, {
              children: t
            })]
          }, t))
        }), d && (0, x.jsx)(`div`, {
          className: `bank-panel-backdrop`,
          onClick: () => f(``),
          children: (0, x.jsxs)(`section`, {
            className: `bank-home-panel`,
            role: `dialog`,
            "aria-modal": `true`,
            "aria-label": d,
            onClick: e => e.stopPropagation(),
            children: [(0, x.jsx)(`button`, {
              className: `bank-dismiss`,
              "aria-label": `닫기`,
              onClick: () => f(``),
              children: `×`
            }), (0, x.jsx)(`h2`, {
              children: d
            }), (0, x.jsxs)(`p`, {
              children: [e || `김우리`, `님, 로그인된 체험 화면이에요.`]
            }), (0, x.jsx)(`p`, {
              children: `실제 금융 거래는 연결되지 않아요.`
            }), d === `전체메뉴` && (0, x.jsx)(`button`, {
              onClick: n,
              children: `로그아웃`
            }), (0, x.jsx)(`button`, {
              className: `bank-panel-confirm`,
              onClick: () => f(``),
              children: `확인`
            })]
          })
        })]
      }), honeyOverlay]
    });
  }
  var D = [`welcome`, `consent`, `identity`, `sms`, `guide`, `id-select`, `id-capture`, `face`, `terms`, `account`, `deposit`, `pin`, `pattern`, `biometric`, `customer`, `withdrawal`, `complete`],
    ie = [`시작하기`, `본인확인`, `본인확인`, `본인확인`, `시작하기`, `비대면 실명확인`, `신분증 확인`, `비대면 실명확인`, `시작하기`, `계좌인증`, `계좌인증`, `우리WON인증서`, `우리WON인증서`, `Face 등록`, `고객정보 등록`, `출금계좌 등록`, `이용 등록 완료`],
    ae = [0, 1, 4, 8, 11, 14, 16],
    oe = [`서비스 소개`, `휴대폰 본인확인`, `비대면 실명확인`, `약관 동의 · 계좌인증`, `인증수단 등록`, `고객정보 · 출금계좌`, `이용 준비 완료`],
    se = [{
      title: (0, x.jsxs)(x.Fragment, {
        children: [`내 모든 금융생활의 중심`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`strong`, {
          children: `우리 WON 뱅킹`
        })]
      }),
      sub: `일상에 필요한 금융을 한곳에서`,
      kind: `won`
    }, {
      title: (0, x.jsxs)(x.Fragment, {
        children: [`중요한 금융 일정을`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`strong`, {
          children: `놓치지 않도록`
        })]
      }),
      sub: `나에게 필요한 소식을 편리하게`,
      kind: `message`
    }, {
      title: (0, x.jsxs)(x.Fragment, {
        children: [`모든 금융회사의 계좌를`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`strong`, {
          children: `한곳에서 관리`
        })]
      }),
      sub: `흩어진 금융도 간편하게 모아보세요`,
      kind: `id`
    }, {
      title: (0, x.jsxs)(x.Fragment, {
        children: [`나의 소중한 금융생활을`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`strong`, {
          children: `더 쉽고 안전하게`
        })]
      }),
      sub: `우리WON인증서로 간편하게`,
      kind: `shield`
    }];
  function O({
    name: e,
    size: t = 22
  }) {
    let n = {
      back: (0, x.jsx)(`path`, {
        d: `m14 5-7 7 7 7`
      }),
      close: (0, x.jsx)(`path`, {
        d: `m6 6 12 12M18 6 6 18`
      }),
      chevron: (0, x.jsx)(`path`, {
        d: `m9 5 7 7-7 7`
      }),
      check: (0, x.jsx)(`path`, {
        d: `m5 12 4 4L19 6`
      }),
      home: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`path`, {
          d: `m3 10 9-7 9 7v11H3Z`
        }), (0, x.jsx)(`path`, {
          d: `M9 21v-8h6v8`
        })]
      }),
      gift: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `4`,
          y: `9`,
          width: `16`,
          height: `12`,
          rx: `2`
        }), (0, x.jsx)(`path`, {
          d: `M3 9h18M12 6v15`
        }), (0, x.jsx)(`path`, {
          d: `M12 7C4 8 5 0 9 3l3 4c8 1 7-7 3-4Z`
        })]
      }),
      chart: (0, x.jsx)(x.Fragment, {
        children: (0, x.jsx)(`path`, {
          d: `M4 3v18h17M8 15l4-5 4 3 5-7`
        })
      }),
      wallet: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `3`,
          y: `5`,
          width: `18`,
          height: `15`,
          rx: `3`
        }), (0, x.jsx)(`path`, {
          d: `M16 10h5v6h-5Z`
        })]
      }),
      menu: (0, x.jsx)(`path`, {
        d: `M4 6h16M4 12h16M4 18h16`
      }),
      lock: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `5`,
          y: `10`,
          width: `14`,
          height: `11`,
          rx: `3`
        }), (0, x.jsx)(`path`, {
          d: `M8 10V7a4 4 0 0 1 8 0v3M12 14v3`
        })]
      }),
      person: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: `12`,
          cy: `8`,
          r: `4`
        }), (0, x.jsx)(`path`, {
          d: `M4 21v-2a8 8 0 0 1 16 0v2`
        })]
      }),
      phone: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `6`,
          y: `2`,
          width: `12`,
          height: `20`,
          rx: `3`
        }), (0, x.jsx)(`path`, {
          d: `M10 18h4`
        })]
      }),
      card: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `2`,
          y: `5`,
          width: `20`,
          height: `15`,
          rx: `3`
        }), (0, x.jsx)(`path`, {
          d: `M2 10h20M6 15h4`
        })]
      }),
      eye: (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`path`, {
          d: `M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z`
        }), (0, x.jsx)(`circle`, {
          cx: `12`,
          cy: `12`,
          r: `3`
        })]
      })
    };
    return (0, x.jsx)(`svg`, {
      width: t,
      height: t,
      viewBox: `0 0 24 24`,
      fill: `none`,
      stroke: `currentColor`,
      strokeWidth: `1.7`,
      strokeLinecap: `round`,
      strokeLinejoin: `round`,
      "aria-hidden": `true`,
      children: n[e] ?? n.card
    });
  }
  function ce({
    label: e,
    hint: t,
    children: n
  }) {
    return (0, x.jsxs)(`div`, {
      className: `field`,
      children: [(0, x.jsxs)(`label`, {
        children: [e, n]
      }), t && (0, x.jsx)(`p`, {
        className: `field-hint`,
        children: t
      })]
    });
  }
  function le({
    title: e,
    children: t,
    onClose: n
  }) {
    let r = (0, y.useRef)(null);
    return (0, y.useEffect)(() => {
      let e = r.current;
      return e.showModal(), () => e.close();
    }, []), (0, x.jsxs)(`dialog`, {
      ref: r,
      "aria-label": e,
      className: `sheet`,
      onCancel: n,
      onClick: e => {
        e.target === e.currentTarget && n();
      },
      children: [(0, x.jsx)(`div`, {
        className: `sheet-handle`
      }), (0, x.jsxs)(`div`, {
        className: `sheet-heading`,
        children: [(0, x.jsx)(`h2`, {
          children: e
        }), (0, x.jsx)(`button`, {
          className: `icon-button`,
          onClick: n,
          "aria-label": `닫기`,
          children: (0, x.jsx)(O, {
            name: `close`
          })
        })]
      }), t]
    });
  }
  function getOnboardingStep() {
    let e = window.location.hash.slice(1);
    return D.includes(e) ? e : `welcome`;
  }
  function BankingOnboarding() {
    let [e, t] = (0, y.useState)(getOnboardingStep),
      [n, r] = (0, y.useState)(0),
      [i, a] = (0, y.useState)(() => new URLSearchParams(location.search).get("view") === "honey");
    (0, y.useEffect)(() => {
      if (e !== `complete` || i) return;
      let t = window.setTimeout(() => a(!0), 1e3);
      return () => window.clearTimeout(t);
    }, [e, i]);
    let [o, s] = (0, y.useState)(!1),
      [c, l] = (0, y.useState)({}),
      [u, d] = (0, y.useState)(``),
      [f, p] = (0, y.useState)(`내국인`),
      [m, h] = (0, y.useState)(``),
      [g, _] = (0, y.useState)(``),
      [v, b] = (0, y.useState)(``),
      [ee, te] = (0, y.useState)(``),
      [C, w] = (0, y.useState)(180),
      [T, ne] = (0, y.useState)(`우리은행`),
      [E, de] = (0, y.useState)(``),
      [fe, pe] = (0, y.useState)(``),
      [me, he] = (0, y.useState)(`신분증`),
      [ge, _e] = (0, y.useState)(``),
      [ve, ye] = (0, y.useState)(``),
      [be, xe] = (0, y.useState)([]),
      [k, A] = (0, y.useState)(``),
      [Se, Ce] = (0, y.useState)(``),
      [we, Te] = (0, y.useState)(``),
      [Ee, j] = (0, y.useState)(``),
      [M, De] = (0, y.useState)(null),
      [Oe, ke] = (0, y.useState)(``),
      Ae = (0, y.useRef)(null),
      je = (0, y.useRef)(null),
      Me = D.indexOf(e),
      Ne = ae.findLastIndex(e => Me >= e),
      Pe = n => {
        n !== e && (t(n), ke(``), window.history.replaceState(null, ``, `#${n}`));
      },
      Fe = () => Pe(D[Math.min(Me + 1, D.length - 1)]);
    (0, y.useEffect)(() => {
      if (!o || M || e === `welcome`) return;
      let n = [],
        r = (e, t) => {
          t(``);
          for (let r = 1; r <= e.length; r++) n.push(() => t(e.slice(0, r)));
        };
      if (e === `consent`) {
        l({});
        for (let e of [`smsService`, `smsPrivacy`]) n.push(() => l(t => ({
          ...t,
          [e]: !0
        })));
      }
      if (e === `identity` && (p(`내국인`), b(`SKT`), r(`김우리`, d), r(`950101`, h), r(`01000000000`, _)), e === `sms` && r(`123456`, te), e === `terms`) for (let e of [`cert`, `privacy`, `unique`]) n.push(() => l(t => ({
        ...t,
        [e]: !0
      })));
      if (e === `account` && (ne(`우리은행`), r(`1002000012345`, de)), e === `deposit` && r(`1234`, pe), e === `pin` && (ye(``), r(`123456`, _e)), e === `pattern`) {
        xe([]);
        for (let e of [0, 1, 4, 7, 8]) n.push(() => xe(t => [...t, e]));
      }
      e === `customer` && (r(`KIM WOORI`, A), r(`woori@example.com`, Ce), r(`서울특별시 중구 세종대로 00`, Te), r(`가상빌딩 101호`, j)), e === `withdrawal` && n.push(() => l(e => ({
        ...e,
        withdrawal: !0
      })));
      let i = n.map((e, t) => window.setTimeout(e, 100 + t / Math.max(n.length, 1) * 650)),
        c = window.setTimeout(() => {
          if (e === `complete`) s(!1), a(!0);else {
            let n = D[Math.min(D.indexOf(e) + 1, D.length - 1)];
            t(n), ke(``), window.history.replaceState(null, ``, `#${n}`);
          }
        }, 1e3);
      return () => {
        window.clearTimeout(c), i.forEach(window.clearTimeout);
      };
    }, [o, e, M]);
    function Ie() {
      ge.length === 6 && (ve ? ve === ge ? (ye(``), _e(``), Pe(`pattern`)) : (ke(`비밀번호가 일치하지 않아요. 다시 입력해 주세요.`), _e(``)) : (ye(ge), _e(``), ke(``)));
    }
    (0, y.useEffect)(() => {
      if (e !== `pin` || M) return;
      let t = e => {
        if (!(e.ctrlKey || e.metaKey || e.altKey || e.isComposing) && !(e.target instanceof HTMLElement && e.target.closest(`input, textarea, select, [contenteditable="true"]`))) {
          if (/^[0-9]$/.test(e.key)) e.preventDefault(), ke(``), _e(t => (t + e.key).slice(0, 6));else if (e.key === `Backspace` || e.key === `Delete`) e.preventDefault(), ke(``), _e(e => e.slice(0, -1));else if (e.key === `Enter`) {
            if (e.preventDefault(), e.repeat) return;
            Ie();
          }
        }
      };
      return window.addEventListener(`keydown`, t), () => window.removeEventListener(`keydown`, t);
    }), (0, y.useEffect)(() => {
      let e = () => {
        t(getOnboardingStep()), ke(``);
      };
      return window.addEventListener(`hashchange`, e), () => window.removeEventListener(`hashchange`, e);
    }, []), (0, y.useEffect)(() => {
      Ae.current?.scrollTo(0, 0), je.current?.focus();
    }, [e]), (0, y.useEffect)(() => {
      if (e !== `sms`) return;
      let t = window.setInterval(() => w(e => Math.max(0, e - 1)), 1e3);
      return () => window.clearInterval(t);
    }, [e]);
    let Le = e => l(t => ({
        ...t,
        [e]: !t[e]
      })),
      Re = e => e.every(e => c[e]),
      ze = e => l(t => ({
        ...t,
        ...Object.fromEntries(e.map(n => [n, !e.every(e => t[e])]))
      })),
      Be = () => {
        d(`김우리`), h(`950101`), _(`01000000000`), b(`SKT`);
      },
      Ve = () => {
        s(!1), l({}), d(``), h(``), _(``), b(``), te(``), de(``), pe(``), _e(``), ye(``), xe([]), A(``), Ce(``), Te(``), j(``), p(`내국인`), w(180), ne(`우리은행`), he(`신분증`), r(0), De(null), Pe(`welcome`);
      },
      He = (e, t, n = !0) => (0, x.jsxs)(`div`, {
        className: `check-row`,
        children: [(0, x.jsxs)(`label`, {
          className: `check-label`,
          children: [(0, x.jsx)(`input`, {
            type: `checkbox`,
            checked: !!c[e],
            onChange: () => Le(e)
          }), (0, x.jsx)(`span`, {
            className: `check-mark`,
            children: (0, x.jsx)(O, {
              name: `check`,
              size: 16
            })
          }), (0, x.jsx)(`span`, {
            children: t
          })]
        }), n && (0, x.jsx)(`button`, {
          className: `icon-button`,
          "aria-label": `${t} 상세 보기`,
          onClick: () => De(t),
          children: (0, x.jsx)(O, {
            name: `chevron`,
            size: 16
          })
        })]
      }, e),
      Ue = (e, t, n, r) => (0, x.jsxs)(`button`, {
        className: `select-card`,
        onClick: r,
        children: [(0, x.jsx)(`span`, {
          className: `small-illustration`,
          children: (0, x.jsx)(O, {
            name: e,
            size: 25
          })
        }), (0, x.jsxs)(`span`, {
          children: [(0, x.jsx)(`strong`, {
            children: t
          }), (0, x.jsx)(`small`, {
            children: n
          })]
        }), (0, x.jsx)(O, {
          name: `chevron`,
          size: 18
        })]
      }),
      We,
      Ge,
      N = (e, t = Fe, n = !1) => (0, x.jsx)(`button`, {
        className: `primary`,
        onClick: t,
        disabled: n,
        children: e
      }),
      Ke = (e, t) => (0, x.jsxs)(`div`, {
        className: `page-title`,
        children: [(0, x.jsx)(`h1`, {
          ref: je,
          tabIndex: -1,
          children: e
        }), t && (0, x.jsx)(`p`, {
          children: t
        })]
      }),
      qe = e => (0, x.jsxs)(`div`, {
        className: `notice`,
        children: [(0, x.jsx)(`span`, {
          className: `info-symbol`,
          children: `i`
        }), (0, x.jsx)(`p`, {
          children: e
        })]
      }),
      Je = (e, t = `가상 정보로 채우기`) => (0, x.jsx)(`button`, {
        className: `sample-button`,
        onClick: e,
        children: t
      });
    switch (e) {
      case `welcome`:
        We = (0, x.jsxs)(`div`, {
          className: `welcome-content`,
          children: [(0, x.jsx)(`div`, {
            className: `welcome-art`,
            children: (0, x.jsx)(Illustration, {
              kind: se[n].kind
            })
          }, n), (0, x.jsxs)(`div`, {
            className: `welcome-copy`,
            "aria-live": `polite`,
            children: [(0, x.jsx)(`p`, {
              children: se[n].sub
            }), (0, x.jsx)(`h1`, {
              ref: je,
              tabIndex: -1,
              children: se[n].title
            })]
          }), (0, x.jsx)(`div`, {
            className: `carousel-dots`,
            children: se.map((e, t) => (0, x.jsx)(`button`, {
              className: t === n ? `active` : ``,
              "aria-label": `소개 ${t + 1}`,
              "aria-pressed": n === t,
              onClick: () => r(t)
            }, t))
          }), (0, x.jsx)(`button`, {
            className: `start-button`,
            onClick: Fe,
            children: `시작하기`
          }), (0, x.jsx)(`button`, {
            className: `text-button login-link`,
            onClick: () => a(!0),
            children: `자동 로그인`
          }), (0, x.jsx)(`span`, {
            className: `welcome-down`,
            "aria-hidden": `true`,
            children: `⌄`
          })]
        }), Ge = (0, x.jsx)(`nav`, {
          className: `bottom-nav`,
          "aria-label": `서비스 메뉴`,
          children: [[`wallet`, `상품`], [`chart`, `자산·소비`], [`home`, `홈`], [`chart`, `주식`], [`gift`, `혜택`]].map(([e, t]) => (0, x.jsxs)(`button`, {
            className: t === `홈` ? `active` : ``,
            onClick: () => t === `홈` ? r(0) : De(`${t} 안내`),
            children: [(0, x.jsx)(O, {
              name: e
            }), (0, x.jsx)(`span`, {
              children: t
            })]
          }, t))
        });
        break;
      case `consent`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`안전한 시작을 위해`, (0, x.jsx)(`br`, {}), `본인확인을 진행할게요`]
          }), `휴대폰 인증에 필요한 약관을 확인해 주세요.`), (0, x.jsx)(Illustration, {
            kind: `message`
          }), (0, x.jsxs)(`div`, {
            className: `agreement-box`,
            children: [(0, x.jsxs)(`button`, {
              className: `all-check ${Re([`smsService`, `smsPrivacy`]) ? `checked` : ``}`,
              onClick: () => ze([`smsService`, `smsPrivacy`]),
              "aria-pressed": Re([`smsService`, `smsPrivacy`]),
              children: [(0, x.jsx)(`span`, {
                className: `round-check`,
                children: (0, x.jsx)(O, {
                  name: `check`,
                  size: 17
                })
              }), `[필수] 전체 동의하기`]
            }), He(`smsService`, `휴대폰 본인확인 서비스 이용약관`), He(`smsPrivacy`, `개인정보 수집·이용 동의`)]
          }), qe(`이 화면은 UI 체험용입니다. 실제 인증문자가 발송되거나 개인정보가 전송되지 않습니다.`)]
        }), Ge = N(`동의하고 진행하기`, Fe, !Re([`smsService`, `smsPrivacy`]));
        break;
      case `identity`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`본인확인을 위해`, (0, x.jsx)(`br`, {}), `정보를 입력해 주세요`]
          }), `체험에는 가상 정보를 이용해 주세요.`), Je(Be), (0, x.jsx)(ce, {
            label: `이름`,
            children: (0, x.jsx)(`input`, {
              value: u,
              onChange: e => d(e.target.value),
              placeholder: `이름 입력`,
              maxLength: 30,
              autoComplete: `off`
            })
          }), (0, x.jsxs)(`fieldset`, {
            className: `segmented`,
            children: [(0, x.jsx)(`legend`, {
              children: `내·외국인 구분`
            }), [`내국인`, `외국인`].map(e => (0, x.jsxs)(`label`, {
              className: f === e ? `selected` : ``,
              children: [(0, x.jsx)(`input`, {
                type: `radio`,
                name: `nationality`,
                checked: f === e,
                onChange: () => p(e)
              }), e]
            }, e))]
          }), (0, x.jsx)(ce, {
            label: `생년월일`,
            hint: `주민등록번호 대신 생년월일 6자리만 입력하는 시안입니다.`,
            children: (0, x.jsx)(`input`, {
              value: m,
              onChange: e => h(e.target.value.replace(/\D/g, ``).slice(0, 6)),
              inputMode: `numeric`,
              placeholder: `예: 950101`
            })
          }), (0, x.jsx)(ce, {
            label: `휴대폰 번호`,
            children: (0, x.jsxs)(`div`, {
              className: `phone-input`,
              children: [(0, x.jsxs)(`select`, {
                "aria-label": `통신사`,
                value: v,
                onChange: e => b(e.target.value),
                children: [(0, x.jsx)(`option`, {
                  value: ``,
                  children: `통신사`
                }), [`SKT`, `KT`, `LG U+`, `알뜰폰`].map(e => (0, x.jsx)(`option`, {
                  children: e
                }, e))]
              }), (0, x.jsx)(`input`, {
                "aria-label": `휴대폰 번호`,
                value: g,
                onChange: e => _(e.target.value.replace(/\D/g, ``).slice(0, 11)),
                inputMode: `tel`,
                placeholder: `숫자만 입력`
              })]
            })
          })]
        }), Ge = N(`인증번호 받기`, () => {
          w(180), te(``), Fe();
        }, !u.trim() || !/^\d{6}$/.test(m) || !/^01\d{8,9}$/.test(g) || !v);
        break;
      case `sms`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`문자메시지로 받은`, (0, x.jsx)(`br`, {}), `인증번호를 입력해 주세요`]
          }), `${g ? g.slice(0, 3) + `-****-` + g.slice(-4) : `체험용 휴대폰`}으로 인증하는 화면입니다.`), (0, x.jsxs)(`div`, {
            className: `demo-note`,
            children: [`체험용 인증번호 `, (0, x.jsx)(`strong`, {
              children: `123456`
            })]
          }), (0, x.jsx)(ce, {
            label: `인증번호`,
            children: (0, x.jsxs)(`div`, {
              className: `with-trailing`,
              children: [(0, x.jsx)(`input`, {
                "aria-label": `인증번호`,
                "aria-describedby": `sms-help`,
                value: ee,
                onChange: e => te(e.target.value.replace(/\D/g, ``).slice(0, 6)),
                placeholder: `6자리 입력`,
                inputMode: `numeric`
              }), (0, x.jsxs)(`span`, {
                className: C === 0 ? `expired` : ``,
                children: [Math.floor(C / 60), `:`, String(C % 60).padStart(2, `0`)]
              }), (0, x.jsx)(`button`, {
                onClick: () => w(180),
                children: `시간연장`
              })]
            })
          }), (0, x.jsx)(`div`, {
            className: `align-right`,
            children: (0, x.jsx)(`button`, {
              className: `text-button`,
              onClick: () => {
                w(180), te(``), ke(`인증번호를 새로 준비했어요. 체험용 번호는 123456입니다.`);
              },
              children: `재요청하기`
            })
          }), (0, x.jsx)(`p`, {
            id: `sms-help`,
            className: `muted`,
            children: `실제 문자 발송 없이 인증 과정을 체험합니다.`
          })]
        }), Ge = N(`인증하기`, () => {
          C === 0 ? ke(`인증 시간이 지났어요. 재요청해 주세요.`) : ee === `123456` ? Fe() : ke(`체험용 인증번호 123456을 입력해 주세요.`);
        }, ee.length !== 6);
        break;
      case `guide`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`반가워요, `, u || `고객`, `님`, (0, x.jsx)(`br`, {}), `이제 시작해 볼까요?`]
          }), `아래 순서로 진행할게요.`), (0, x.jsx)(`div`, {
            className: `journey`,
            children: [[`card`, `비대면 실명확인`, `신분증을 준비해 주세요.`], [`lock`, `인증수단 등록`, `나만의 비밀번호와 패턴을 등록해요.`], [`person`, `고객정보 등록`, `고객님의 정보를 확인해요.`], [`wallet`, `출금계좌 등록`, `이용할 계좌를 확인하면 준비 끝!`]].map(([e, t, n], r) => (0, x.jsxs)(`div`, {
              className: `journey-item`,
              children: [(0, x.jsx)(`span`, {
                className: `journey-icon color-${r}`,
                children: (0, x.jsx)(O, {
                  name: e
                })
              }), (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`strong`, {
                  children: t
                }), (0, x.jsx)(`p`, {
                  children: n
                })]
              })]
            }, t))
          }), qe(`신분증 촬영과 계좌 확인은 준비된 가상 정보로 진행됩니다.`)]
        }), Ge = N(`신분증 확인하기`);
        break;
      case `id-select`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`인증할 신분증을`, (0, x.jsx)(`br`, {}), `선택해 주세요`]
          })), (0, x.jsx)(Illustration, {
            kind: `id`
          }), Ue(`card`, `신분증`, `주민등록증 또는 운전면허증`, () => {
            he(`신분증`), Fe();
          }), Ue(`phone`, `모바일 신분증`, `모바일 신분증으로 확인`, () => {
            he(`모바일 신분증`), Fe();
          }), qe(`실물 신분증을 업로드하지 않습니다. 다음 화면에서 촬영 UI를 체험할 수 있어요.`)]
        });
        break;
      case `id-capture`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [me, `을`, (0, x.jsx)(`br`, {}), `확인해 주세요`]
          }), `신분증이 영역 안에 들어오도록 맞춰 주세요.`), (0, x.jsxs)(`div`, {
            className: `camera-demo`,
            children: [(0, x.jsx)(`span`, {
              className: `camera-tag`,
              children: `촬영 화면 미리보기`
            }), (0, x.jsxs)(`div`, {
              className: `sample-id`,
              children: [(0, x.jsxs)(`span`, {
                children: [`주민등록증 `, (0, x.jsx)(`small`, {
                  children: `견본`
                })]
              }), (0, x.jsxs)(`div`, {
                className: `sample-id-body`,
                children: [(0, x.jsx)(O, {
                  name: `person`,
                  size: 48
                }), (0, x.jsxs)(`div`, {
                  children: [(0, x.jsx)(`strong`, {
                    children: `김우리`
                  }), (0, x.jsx)(`p`, {
                    children: `950101-•••••••`
                  }), (0, x.jsx)(`i`, {}), (0, x.jsx)(`i`, {})]
                })]
              }), (0, x.jsx)(`small`, {
                children: `실제 효력이 없는 시연용 이미지`
              })]
            }), (0, x.jsx)(`span`, {
              className: `camera-corner tl`
            }), (0, x.jsx)(`span`, {
              className: `camera-corner tr`
            }), (0, x.jsx)(`span`, {
              className: `camera-corner bl`
            }), (0, x.jsx)(`span`, {
              className: `camera-corner br`
            })]
          }), qe(`빛이 반사되지 않도록 신분증을 놓아 주세요. 체험 중에는 카메라가 실행되지 않습니다.`)]
        }), Ge = N(`가상 신분증으로 확인하기`);
        break;
      case `face`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`본인확인을 위해`, (0, x.jsx)(`br`, {}), `얼굴을 확인할게요`]
          }), `밝은 곳에서 정면을 바라봐 주세요.`), (0, x.jsx)(Illustration, {
            kind: `face`
          }), (0, x.jsxs)(`div`, {
            className: `tips`,
            children: [(0, x.jsx)(`p`, {
              children: `모자와 마스크를 벗고 얼굴을 맞춰 주세요.`
            }), (0, x.jsx)(`p`, {
              children: `얼굴이 화면 안에 잘 들어오도록 해 주세요.`
            })]
          }), qe(`카메라 접근이나 얼굴 정보 수집 없이 다음 화면으로 이동합니다.`)]
        }), Ge = N(`얼굴 확인 체험하기`);
        break;
      case `terms`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`서비스 이용을 위한`, (0, x.jsx)(`br`, {}), `약관에 동의해 주세요`]
          })), (0, x.jsxs)(`div`, {
            className: `agreement-box`,
            children: [(0, x.jsxs)(`button`, {
              className: `all-check ${Re([`cert`, `privacy`, `unique`]) ? `checked` : ``}`,
              "aria-pressed": Re([`cert`, `privacy`, `unique`]),
              onClick: () => ze([`cert`, `privacy`, `unique`]),
              children: [(0, x.jsx)(`span`, {
                className: `round-check`,
                children: (0, x.jsx)(O, {
                  name: `check`,
                  size: 17
                })
              }), `[필수] 전체 동의하기`]
            }), He(`cert`, `우리WON인증서 서비스 이용약관`), He(`privacy`, `개인정보 수집·이용 동의`), He(`unique`, `고유식별정보 처리 동의`)]
          }), (0, x.jsxs)(`div`, {
            className: `agreement-box optional`,
            children: [He(`cloud`, `[선택] 클라우드 저장 동의`), He(`mydata`, `[선택] 마이데이터 서비스 가입`), He(`benefit`, `[선택] 혜택·이벤트 안내 동의`)]
          }), qe(`선택 항목에 동의하지 않아도 다음 단계로 진행할 수 있어요. 약관 본문은 퍼블리싱 확인용 예시입니다.`)]
        }), Ge = N(`동의하고 계속하기`, Fe, !Re([`cert`, `privacy`, `unique`]));
        break;
      case `account`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`우리WON인증서 발급을 위해`, (0, x.jsx)(`br`, {}), `계좌를 확인할게요`]
          }), `본인 명의의 입출금 계좌를 입력해 주세요.`), Je(() => de(`1002000000000`)), (0, x.jsx)(ce, {
            label: `은행 / 증권사`,
            children: (0, x.jsx)(`select`, {
              value: T,
              onChange: e => ne(e.target.value),
              children: [`우리은행`, `국민은행`, `신한은행`, `하나은행`, `NH농협은행`, `카카오뱅크`].map(e => (0, x.jsx)(`option`, {
                children: e
              }, e))
            })
          }), (0, x.jsx)(ce, {
            label: `계좌번호`,
            children: (0, x.jsx)(`input`, {
              value: E,
              onChange: e => de(e.target.value.replace(/\D/g, ``).slice(0, 16)),
              inputMode: `numeric`,
              placeholder: `'-' 없이 숫자만 입력`
            })
          }), (0, x.jsxs)(`div`, {
            className: `account-explainer`,
            children: [(0, x.jsx)(`span`, {
              className: `small-illustration`,
              children: (0, x.jsx)(O, {
                name: `wallet`,
                size: 28
              })
            }), (0, x.jsxs)(`div`, {
              children: [(0, x.jsx)(`strong`, {
                children: `1원으로 간편하게 확인해요`
              }), (0, x.jsxs)(`p`, {
                children: [`입금자명에 표시된 숫자 4자리를`, (0, x.jsx)(`br`, {}), `다음 화면에서 입력해 주세요.`]
              })]
            })]
          }), qe(`실제 계좌 조회나 1원 송금은 발생하지 않아요.`)]
        }), Ge = N(`1원 인증 체험하기`, Fe, E.length < 10);
        break;
      case `deposit`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsxs)(`em`, {
              children: [T, ` `, E ? `•••• ` + E.slice(-4) : `•••• 0000`]
            }), (0, x.jsx)(`br`, {}), `계좌로 1원을 보냈어요`]
          }), `입금 내역에서 인증번호를 확인하는 화면입니다.`), (0, x.jsxs)(`div`, {
            className: `deposit-card`,
            children: [(0, x.jsx)(`span`, {
              children: `입금자명`
            }), (0, x.jsxs)(`strong`, {
              children: [`우리 `, (0, x.jsx)(`b`, {
                children: `1234`
              })]
            }), (0, x.jsxs)(`div`, {
              children: [(0, x.jsx)(`span`, {
                children: `입금 금액`
              }), (0, x.jsx)(`strong`, {
                children: `1원`
              })]
            }), (0, x.jsx)(`small`, {
              children: `가상 입금 내역 · 실제 송금 없음`
            })]
          }), (0, x.jsx)(ce, {
            label: `인증번호`,
            hint: `위 가상 입금 내역의 숫자 4자리를 입력해 주세요.`,
            children: (0, x.jsx)(`input`, {
              value: fe,
              onChange: e => pe(e.target.value.replace(/\D/g, ``).slice(0, 4)),
              inputMode: `numeric`,
              placeholder: `4자리 입력`
            })
          })]
        }), Ge = N(`인증하기`, () => fe === `1234` ? Fe() : ke(`가상 입금 내역의 인증번호 1234를 입력해 주세요.`), fe.length !== 4);
        break;
      case `pin`:
        We = (0, x.jsxs)(`div`, {
          className: `pin-page`,
          children: [Ke(ve ? (0, x.jsxs)(x.Fragment, {
            children: [`비밀번호를`, (0, x.jsx)(`br`, {}), `한 번 더 입력해 주세요`]
          }) : (0, x.jsxs)(x.Fragment, {
            children: [`인증서 비밀번호를`, (0, x.jsx)(`br`, {}), `등록해 주세요`]
          }), `체험용 숫자 6자리를 입력해 주세요.`), (0, x.jsx)(`div`, {
            className: `pin-dots`,
            "aria-label": `${ge.length}자리 입력됨`,
            children: Array.from({
              length: 6
            }, (e, t) => (0, x.jsx)(`span`, {
              className: ge.length > t ? `filled` : ``
            }, t))
          }), (0, x.jsxs)(`p`, {
            className: `muted`,
            children: [`실제 사용 중인 비밀번호는 입력하지 마세요.`, (0, x.jsx)(`br`, {}), `키보드 숫자 입력 · Backspace 삭제 · Enter 확인`]
          }), (0, x.jsx)(`div`, {
            className: `keypad`,
            children: [`1`, `2`, `3`, `4`, `5`, `6`, `7`, `8`, `9`, `전체삭제`, `0`, `⌫`].map(e => (0, x.jsx)(`button`, {
              "aria-label": e === `⌫` ? `한 자리 지우기` : e,
              onClick: () => {
                ke(``), _e(t => e === `전체삭제` ? `` : e === `⌫` ? t.slice(0, -1) : (t + e).slice(0, 6));
              },
              children: e
            }, e))
          })]
        }), Ge = N(ve ? `비밀번호 확인` : `다음`, Ie, ge.length !== 6);
        break;
      case `pattern`:
        We = (0, x.jsxs)(`div`, {
          className: `pattern-page`,
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`간편하게 사용할`, (0, x.jsx)(`br`, {}), `패턴을 등록해 주세요`]
          }), `점을 순서대로 눌러 4개 이상 연결해 주세요.`), (0, x.jsxs)(`div`, {
            className: `pattern-grid`,
            children: [(0, x.jsx)(`svg`, {
              viewBox: `0 0 240 240`,
              "aria-hidden": `true`,
              children: (0, x.jsx)(`polyline`, {
                points: be.map(e => `${40 + e % 3 * 80},${40 + Math.floor(e / 3) * 80}`).join(` `),
                fill: `none`,
                stroke: `#73adf7`,
                strokeWidth: `4`,
                strokeLinejoin: `round`
              })
            }), Array.from({
              length: 9
            }, (e, t) => (0, x.jsx)(`button`, {
              "aria-label": `패턴 ${t + 1}번 점`,
              "aria-pressed": be.includes(t),
              className: be.includes(t) ? `selected` : ``,
              onClick: () => xe(e => e.includes(t) ? e : [...e, t]),
              children: (0, x.jsx)(`span`, {})
            }, t))]
          }), (0, x.jsx)(`button`, {
            className: `text-button`,
            onClick: () => xe([]),
            children: `다시 그리기`
          }), (0, x.jsx)(`p`, {
            className: `muted`,
            children: `이 패턴은 저장되지 않습니다.`
          })]
        }), Ge = (0, x.jsxs)(x.Fragment, {
          children: [N(`패턴 등록 체험 완료`, () => {
            xe([]), Fe();
          }, be.length < 4), (0, x.jsx)(`button`, {
            className: `footer-link`,
            onClick: () => {
              xe([]), Fe();
            },
            children: `나중에 등록하기`
          })]
        });
        break;
      case `biometric`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`더 빠르고 간편하게`, (0, x.jsx)(`br`, {}), `Face로 인증하세요`]
          }), `생체인증으로 편리하게 이용할 수 있어요.`), (0, x.jsx)(Illustration, {
            kind: `face`
          }), qe(`생체정보는 수집하지 않습니다. 등록 버튼을 누르면 체험 안내가 표시됩니다.`)]
        }), Ge = (0, x.jsxs)(`div`, {
          className: `button-pair`,
          children: [(0, x.jsx)(`button`, {
            className: `secondary`,
            onClick: Fe,
            children: `다음에`
          }), N(`생체인증 등록`, () => De(`생체인증 체험`))]
        });
        break;
      case `customer`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`고객님의 정보가 맞는지`, (0, x.jsx)(`br`, {}), `확인해 주세요`]
          })), Je(() => {
            A(`KIM WOORI`), Ce(`woori@example.com`), Te(`서울특별시 중구 세종대로 00`), j(`가상빌딩 101호`);
          }), (0, x.jsx)(ce, {
            label: `영문 이름`,
            children: (0, x.jsx)(`input`, {
              value: k,
              onChange: e => A(e.target.value.toUpperCase()),
              placeholder: `예: KIM WOORI`,
              maxLength: 60
            })
          }), (0, x.jsx)(ce, {
            label: `휴대폰 번호`,
            children: (0, x.jsx)(`input`, {
              value: g || `01000000000`,
              readOnly: !0,
              className: `read-only`
            })
          }), (0, x.jsx)(ce, {
            label: `자택주소`,
            children: (0, x.jsx)(`input`, {
              value: we,
              onChange: e => Te(e.target.value),
              placeholder: `가상 주소 입력`,
              maxLength: 120
            })
          }), (0, x.jsx)(ce, {
            label: `상세주소`,
            children: (0, x.jsx)(`input`, {
              value: Ee,
              onChange: e => j(e.target.value),
              placeholder: `상세주소 입력 (선택)`,
              maxLength: 80
            })
          }), (0, x.jsx)(ce, {
            label: `이메일`,
            children: (0, x.jsx)(`input`, {
              type: `email`,
              value: Se,
              onChange: e => Ce(e.target.value),
              placeholder: `example@email.com`,
              maxLength: 100
            })
          })]
        }), Ge = N(`정보 확인하기`, Fe, !/^[A-Z][A-Z\s-]+$/.test(k.trim()) || !we.trim() || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(Se));
        break;
      case `withdrawal`:
        We = (0, x.jsxs)(x.Fragment, {
          children: [Ke((0, x.jsxs)(x.Fragment, {
            children: [`출금계좌로 등록할 계좌를`, (0, x.jsx)(`br`, {}), `확인해 주세요`]
          }), `확인한 계좌를 출금계좌로 등록할게요.`), (0, x.jsxs)(`label`, {
            className: `withdrawal-card`,
            children: [(0, x.jsx)(`span`, {
              className: `bank-symbol`,
              children: `W`
            }), (0, x.jsxs)(`span`, {
              children: [(0, x.jsx)(`strong`, {
                children: `저축예금`
              }), (0, x.jsxs)(`small`, {
                children: [T, ` · •••• `, E.slice(-4) || `0000`]
              })]
            }), (0, x.jsx)(`input`, {
              type: `checkbox`,
              checked: !!c.withdrawal,
              onChange: () => Le(`withdrawal`)
            }), (0, x.jsx)(`span`, {
              className: `round-check`,
              children: (0, x.jsx)(O, {
                name: `check`,
                size: 17
              })
            })]
          }), (0, x.jsx)(`p`, {
            className: `field-hint`,
            children: `등록할 계좌를 선택해 주세요.`
          }), (0, x.jsx)(`div`, {
            className: `bottom-notice`,
            children: qe(`계좌와 이체 한도는 화면 시연용입니다. 실제 계좌 등록이나 한도 변경은 이루어지지 않습니다.`)
          })]
        }), Ge = N(`출금계좌 등록하기`, Fe, !c.withdrawal);
        break;
      case `complete`:
        We = (0, x.jsxs)(`div`, {
          className: `complete-page`,
          children: [(0, x.jsx)(Illustration, {
            kind: `success`
          }), Ke((0, x.jsxs)(x.Fragment, {
            children: [`우리WON뱅킹을 이용할`, (0, x.jsx)(`br`, {}), `준비가 끝났어요`]
          }), `${u || `고객`}님, 새로운 금융생활을 시작해 보세요.`), (0, x.jsxs)(`div`, {
            className: `completion-summary`,
            children: [(0, x.jsxs)(`div`, {
              children: [(0, x.jsx)(`span`, {
                children: `본인확인`
              }), (0, x.jsx)(`strong`, {
                children: `체험 완료`
              })]
            }), (0, x.jsxs)(`div`, {
              children: [(0, x.jsx)(`span`, {
                children: `인증수단`
              }), (0, x.jsx)(`strong`, {
                children: `등록 과정 확인`
              })]
            }), (0, x.jsxs)(`div`, {
              children: [(0, x.jsx)(`span`, {
                children: `출금계좌`
              }), (0, x.jsxs)(`strong`, {
                children: [T, ` · •••• `, E.slice(-4) || `0000`]
              })]
            })]
          }), (0, x.jsxs)(`p`, {
            className: `muted`,
            children: [`UI 체험이 완료되었습니다.`, (0, x.jsx)(`br`, {}), `실제 회원가입·인증서 발급은 이루어지지 않았어요.`]
          })]
        }), Ge = (0, x.jsxs)(x.Fragment, {
          children: [N(`WON뱅킹 시작하기`, () => {
            a(!0);
          }), (0, x.jsx)(`button`, {
            className: `footer-link`,
            onClick: Ve,
            children: `처음부터 다시 보기`
          })]
        });
    }
    return i ? (0, x.jsx)(BankingHome, {
      name: u,
      account: E,
      onLogout: () => {
        a(!1), Ve();
      }
    }) : (0, x.jsxs)(`div`, {
      className: `studio`,
      children: [(0, x.jsxs)(`header`, {
        className: `studio-header`,
        children: [(0, x.jsxs)(`a`, {
          href: `#welcome`,
          className: `brand`,
          children: [(0, x.jsx)(`span`, {
            className: `brand-symbol`
          }), (0, x.jsxs)(`span`, {
            children: [`우리`, (0, x.jsx)(`span`, {
              className: `brand-won`,
              children: `WON`
            }), `뱅킹`]
          })]
        }), (0, x.jsxs)(`span`, {
          className: `prototype-badge`,
          children: [(0, x.jsx)(`span`, {}), ` UI PROTOTYPE`]
        })]
      }), (0, x.jsxs)(`div`, {
        className: `studio-layout`,
        children: [(0, x.jsxs)(`aside`, {
          className: `presentation`,
          children: [(0, x.jsx)(`div`, {
            className: `eyebrow`,
            children: `WOORI WON BANKING`
          }), (0, x.jsxs)(`h2`, {
            children: [`우리의 첫 만남,`, (0, x.jsx)(`br`, {}), (0, x.jsx)(`span`, {
              children: `금융이 더 쉬워지는 시작.`
            })]
          }), (0, x.jsxs)(`p`, {
            className: `presentation-description`,
            children: [`시작하기부터 이용 준비까지.`, (0, x.jsx)(`br`, {}), `우리WON뱅킹의 첫 이용 과정을 만나보세요.`]
          }), (0, x.jsx)(`nav`, {
            className: `flow-nav`,
            "aria-label": `미리 볼 과정`,
            children: oe.map((e, t) => (0, x.jsxs)(`button`, {
              className: `${Ne === t ? `current` : ``} ${Ne > t ? `visited` : ``}`,
              onClick: () => Pe(D[ae[t]]),
              children: [(0, x.jsx)(`span`, {
                children: Ne > t ? (0, x.jsx)(O, {
                  name: `check`,
                  size: 13
                }) : String(t + 1).padStart(2, `0`)
              }), e, Ne === t && (0, x.jsx)(`span`, {
                className: `viewing`,
                children: `미리 보는 중`
              })]
            }, e))
          }), (0, x.jsxs)(`div`, {
            className: `presentation-note`,
            children: [(0, x.jsx)(`span`, {
              className: `note-line`
            }), (0, x.jsxs)(`p`, {
              children: [`화면과 흐름을 확인하기 위한 비공식 UI 시안입니다.`, (0, x.jsx)(`br`, {}), `입력 정보는 서버에 전송하거나 저장하지 않습니다.`]
            })]
          })]
        }), (0, x.jsxs)(`div`, {
          className: `device-area`,
          children: [(0, x.jsxs)(`div`, {
            className: `device ${e === `welcome` ? `is-welcome` : ``}`,
            children: [(0, x.jsxs)(`div`, {
              className: `device-status`,
              "aria-hidden": `true`,
              children: [(0, x.jsx)(`span`, {
                children: `9:41`
              }), (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`span`, {
                  className: `signal`,
                  children: `▂▄▆█`
                }), (0, x.jsxs)(`svg`, {
                  width: `17`,
                  height: `13`,
                  viewBox: `0 0 20 15`,
                  children: [(0, x.jsx)(`path`, {
                    d: `M1 4q9-7 18 0M4 7q6-5 12 0M7 10q3-3 6 0`,
                    fill: `none`,
                    stroke: `currentColor`,
                    strokeWidth: `2`
                  }), (0, x.jsx)(`circle`, {
                    cx: `10`,
                    cy: `13`,
                    r: `1.3`
                  })]
                }), (0, x.jsx)(`span`, {
                  className: `battery`
                })]
              })]
            }), (0, x.jsx)(`header`, {
              className: `app-header`,
              children: e === `welcome` ? (0, x.jsxs)(x.Fragment, {
                children: [(0, x.jsxs)(`span`, {
                  className: `mini-brand`,
                  children: [`우리`, (0, x.jsx)(`span`, {
                    children: `WON`
                  }), `뱅킹`]
                }), (0, x.jsx)(`button`, {
                  className: `icon-button`,
                  "aria-label": `화면 목록`,
                  onClick: () => De(`화면 목록`),
                  children: (0, x.jsx)(O, {
                    name: `menu`
                  })
                })]
              }) : (0, x.jsxs)(x.Fragment, {
                children: [(0, x.jsx)(`button`, {
                  className: `icon-button`,
                  "aria-label": `이전 화면`,
                  onClick: () => Pe(D[Math.max(0, Me - 1)]),
                  children: (0, x.jsx)(O, {
                    name: `back`
                  })
                }), (0, x.jsx)(`span`, {
                  children: ie[Me]
                }), (0, x.jsx)(`button`, {
                  className: `icon-button`,
                  "aria-label": `시작 화면으로 나가기`,
                  onClick: () => De(`시작 화면으로 이동`),
                  children: (0, x.jsx)(O, {
                    name: `close`,
                    size: 20
                  })
                })]
              })
            }), e !== `welcome` && (0, x.jsx)(`div`, {
              className: `progress-track`,
              role: `progressbar`,
              "aria-label": `이용 등록 진행률`,
              "aria-valuenow": Me,
              "aria-valuemin": 0,
              "aria-valuemax": 16,
              children: (0, x.jsx)(`span`, {
                style: {
                  width: `${Me / 16 * 100}%`
                }
              })
            }), e !== `welcome` && (0, x.jsxs)(`div`, {
              className: `auto-preview-bar`,
              children: [(0, x.jsx)(`span`, {
                children: o ? `과정 미리보기 · 화면마다 1초` : `입력 없이 등록 과정을 둘러보세요`
              }), (0, x.jsx)(`button`, {
                type: `button`,
                onClick: () => {
                  s(e => !e), ke(``);
                },
                children: o ? `일시정지` : `자동으로 넘어가기`
              })]
            }), (0, x.jsxs)(`main`, {
              ref: Ae,
              className: `screen-content screen-${e}`,
              children: [We, Oe && (0, x.jsx)(`p`, {
                role: `alert`,
                className: `error-message`,
                children: Oe
              })]
            }), Ge && (0, x.jsx)(`footer`, {
              className: `screen-footer ${e === `welcome` ? `welcome-footer` : ``}`,
              children: Ge
            }), (0, x.jsx)(`div`, {
              className: `home-indicator`,
              "aria-hidden": `true`,
              children: (0, x.jsx)(`span`, {})
            })]
          }), (0, x.jsxs)(`div`, {
            className: `device-caption`,
            children: [(0, x.jsx)(`span`, {
              children: `WON BANKING`
            }), (0, x.jsxs)(`span`, {
              children: [String(Me + 1).padStart(2, `0`), ` / `, D.length, ` SCREENS`]
            })]
          })]
        })]
      }), (0, x.jsxs)(`footer`, {
        className: `studio-footer`,
        children: [(0, x.jsx)(`span`, {
          children: `우리 WON뱅킹 · 최초 이용 등록`
        }), (0, x.jsx)(`span`, {
          children: `DESIGN PREVIEW / 2026`
        })]
      }), M && (0, x.jsx)(le, {
        title: M,
        onClose: () => De(null),
        children: M === `화면 목록` ? (0, x.jsx)(`div`, {
          className: `screen-menu`,
          children: D.map((e, t) => (0, x.jsxs)(`button`, {
            onClick: () => {
              Pe(e), De(null);
            },
            children: [(0, x.jsx)(`span`, {
              children: String(t + 1).padStart(2, `0`)
            }), ie[t], (0, x.jsx)(O, {
              name: `chevron`,
              size: 16
            })]
          }, e))
        }) : M === `시작 화면으로 이동` ? (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`p`, {
            className: `modal-copy`,
            children: `진행 중인 체험을 종료할까요? 입력한 가상 정보가 초기화됩니다.`
          }), (0, x.jsxs)(`div`, {
            className: `button-pair`,
            children: [(0, x.jsx)(`button`, {
              className: `secondary`,
              onClick: () => De(null),
              children: `계속 진행`
            }), N(`종료하기`, Ve)]
          })]
        }) : M === `생체인증 체험` ? (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(Illustration, {
            kind: `face`
          }), (0, x.jsx)(`p`, {
            className: `modal-copy`,
            children: `생체인증 등록 화면을 확인했어요. 실제 얼굴 정보는 수집하거나 등록하지 않습니다.`
          }), N(`다음으로`, () => {
            De(null), Fe();
          })]
        }) : M.endsWith(`안내`) ? (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`p`, {
            className: `modal-copy`,
            children: M === `홈 화면 안내` ? `최초 이용 등록 화면의 체험을 모두 마쳤어요. 등록 후 홈 화면은 다음 퍼블리싱 범위입니다.` : M === `로그인 안내` ? `이번 시안은 처음 이용하는 고객의 시작하기 과정입니다. 기존 고객 로그인은 다음 퍼블리싱 범위입니다.` : `이번 시안에서는 시작하기 이후의 이용 등록 과정을 확인할 수 있어요.`
          }), N(`확인`, () => De(null))]
        }) : (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`span`, {
            className: `terms-badge`,
            children: `퍼블리싱 확인용 예시`
          }), (0, x.jsxs)(`div`, {
            className: `terms-copy`,
            children: [(0, x.jsx)(`h3`, {
              children: M.replace(`[필수] `, ``).replace(`[선택] `, ``)
            }), (0, x.jsx)(`p`, {
              children: `이 내용은 화면 구성과 동의 동작을 확인하기 위한 예시이며, 우리은행의 실제 약관이 아닙니다.`
            }), (0, x.jsx)(`h4`, {
              children: `1. 이용 목적`
            }), (0, x.jsx)(`p`, {
              children: `본인확인, 인증수단 등록 및 금융서비스 이용 준비에 필요한 안내와 동의 화면을 확인합니다.`
            }), (0, x.jsx)(`h4`, {
              children: `2. 체험 정보 처리`
            }), (0, x.jsx)(`p`, {
              children: `입력한 값은 현재 화면을 표시하는 동안만 사용합니다. 서버 전송, 브라우저 저장소 저장, 실제 인증은 수행하지 않습니다.`
            }), (0, x.jsx)(`h4`, {
              children: `3. 동의 여부`
            }), (0, x.jsx)(`p`, {
              children: `필수 동의는 다음 화면 진행을 위한 UI 조건입니다. 선택 항목은 동의하지 않아도 계속할 수 있습니다.`
            }), (0, x.jsx)(`h4`, {
              children: `4. 실제 서비스 적용 전`
            }), (0, x.jsx)(`p`, {
              children: `실제 제공 주체의 약관과 개인정보 처리방침으로 교체하고, 별도의 인증·계좌 연동 절차를 구현해야 합니다.`
            })]
          }), N(`확인했어요`, () => De(null))]
        })
      })]
    });
  }
  function fe({
    kind: e
  }) {
    let t = (0, x.jsx)(`path`, {
      d: `M39 23c-9-5-18 1-12 7 3 3 13 2 13 10 0 8-12 10-19 5M32 17v35`,
      stroke: `white`,
      strokeWidth: `5`,
      strokeLinecap: `round`
    });
    return (0, x.jsx)(`svg`, {
      viewBox: `0 0 72 72`,
      fill: `none`,
      "aria-hidden": `true`,
      children: e === `coin` ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: `36`,
          cy: `36`,
          r: `26`,
          fill: `#ffd044`
        }), (0, x.jsx)(`g`, {
          transform: `translate(4 0)`,
          children: t
        })]
      }) : e === `bank` ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`path`, {
          d: `M14 28v-6L36 10l22 12v6z`,
          fill: `#c7d4e7`
        }), (0, x.jsx)(`rect`, {
          x: `14`,
          y: `27`,
          width: `44`,
          height: `29`,
          rx: `3`,
          fill: `#c7d4e7`
        }), [21, 33, 45].map(e => (0, x.jsx)(`rect`, {
          x: e,
          y: `32`,
          width: `5`,
          height: `16`,
          rx: `1.5`,
          fill: `white`
        }, e)), (0, x.jsx)(`rect`, {
          x: `13`,
          y: `53`,
          width: `46`,
          height: `8`,
          rx: `3`,
          fill: `#298ef0`
        }), (0, x.jsx)(`circle`, {
          cx: `35`,
          cy: `23`,
          r: `4`,
          fill: `#2ac8e8`
        }), (0, x.jsx)(`circle`, {
          cx: `39`,
          cy: `23`,
          r: `4`,
          fill: `#082bba`
        })]
      }) : e === `transfer` ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: `32`,
          cy: `32`,
          r: `25`,
          fill: `#60bfd2`
        }), t, (0, x.jsx)(`circle`, {
          cx: `52`,
          cy: `51`,
          r: `14`,
          fill: `#16879d`
        }), (0, x.jsx)(`path`, {
          d: `M45 51h13m-5-5 5 5-5 5`,
          stroke: `white`,
          strokeWidth: `4`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        })]
      }) : e === `globe` ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: `33`,
          cy: `33`,
          r: `26`,
          fill: `#9ce1f3`
        }), (0, x.jsx)(`path`, {
          d: `M26 8c-7 2-13 8-17 14l7 12c2 3 9 2 12-4l7-4c4-4-4-10-5-17M56 21l-14 5c-5 3-3 10 4 12l-1 11-12 9c9 2 22-5 26-16 3-9 1-15-3-21Z`,
          fill: `#50bfdf`
        }), (0, x.jsx)(`rect`, {
          x: `39`,
          y: `44`,
          width: `24`,
          height: `21`,
          rx: `7`,
          fill: `#286cf2`
        }), (0, x.jsx)(`path`, {
          d: `m47 48 4 4 4-4M46 55h10M51 52v9`,
          stroke: `white`,
          strokeWidth: `2.4`,
          strokeLinecap: `round`
        })]
      }) : e === `won` ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: `35`,
          cy: `37`,
          r: `26`,
          fill: `#ffd044`
        }), (0, x.jsx)(`path`, {
          d: `m21 28 7 23 7-21 7 21 7-23M18 37h34`,
          stroke: `white`,
          strokeWidth: `5`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        }), (0, x.jsx)(`path`, {
          d: `m45 12 13 0v13M58 12 45 25`,
          stroke: `#ff8500`,
          strokeWidth: `6`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        })]
      }) : (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`path`, {
          d: `M31 32 22 14c-1-3 0-5 3-5h9l17 23M31 41 22 59c-1 3 0 5 3 5h9l17-23`,
          fill: `#5275ff`
        }), (0, x.jsx)(`path`, {
          d: `M12 28h42c7 0 13 6 13 10s-6 8-13 8H15L8 32c-1-3 0-4 4-4Z`,
          fill: `#a0c5ff`
        }), [31, 42, 53].map(e => (0, x.jsx)(`rect`, {
          x: e,
          y: `35`,
          width: `7`,
          height: `4`,
          rx: `2`,
          fill: `white`
        }, e))]
      })
    });
  }
  var pe = new URL(`./woori-global-home-reference-B2__Fike.png`, import.meta.url).href,
    me = [[`Convenience Services`, [`Woori WONday Insurance`, `Woori WON Mobile`, `Woori WON Wallet`, `Mobile ID`, `To the Moon Tickets`, `Mobile IOU`, `WON Real Estate`, `Tax Refund`, `Rental AI Guardian`, `Commercial Property AI Guardian`, `Property Transaction AI Diagnosis`, `Real Estate AI Guide`, `WON Arte Gallery`, `Woori WON Pay`, `Woori Zero Pay`, `Silson24`]], [`Transfers / Withdrawals`, [`Immediate / Scheduled Transfer`, `Multiple Transfers`, `Manage Automatic Transfers`, `Transfer History`, `Transfer Management`, `Split the Bill`, `ATM / Branch Withdrawal`, `Mistaken Transfer Refund`]], [`Account Inquiry / Management`, [`All Accounts`, `Closed Accounts`, `Integrated Account Management`, `Loan Management`, `Retirement Pension Management`, `Housing Subscription Management`, `Find Dormant Deposits / Insurance`, `Change Pension Account`, `Open Banking Management`, `MyData Management`]], [`Foreign Currency / Overseas`, [`Currency Exchange Wallet`, `Wibee Travel`, `International Transfer`, `All Foreign Currency Services`, `Pre-open an Overseas Account`]], [`Bills / Taxes`, [`Pay Bills / Taxes`, `Bill / Tax Payment History`, `Register / View Automatic Payments`, `University Tuition Payment / Inquiry`, `Court Fee Payment / Inquiry`]], [`Products`, [`Deposit / Savings Accounts`, `Loans`, `Retirement Pension`, `Housing Subscription`, `Funds`, `Trusts`, `ISA`, `Foreign Currency Products`, `Gold / Silver`, `Insurance`, `Sole Proprietors`, `Yellow Umbrella Mutual Aid`, `Woori Financial Group`]], [`Cards`, [`Explore Woori Cards`, `Woori Card History / Management`, `University Student ID Card`, `Explore Samsung Cards`]], [`Benefits`, [`Events`, `WON PLAY`, `Earn Free Honey Money`, `Coupons`, `eSports`, `Woori Kids`, `Woori Teen Teen`, `Woori Twenties`, `Woori Office Celeb`, `Woori Wonder Life`, `Dedicated Staff Service`, `TWO CHAIRS`, `Financial Vouchers`]], [`Giving / Inclusion`, [`Donate to Goodwill Store`, `AI Inclusive Debt Assessment`, `Good Local Businesses`, `Donations`]], [`Certificates / Documents`, [`Issue Certificates / Public Documents`, `Electronic Document Wallet`, `Woori Power of Attorney`]], [`Branches / ATMs`, [`Find a Branch / ATM`, `Restore ATM Limit`]], [`Banking Support`, [`Customer Identification (KYC)`, `Self-certification (FATCA / CRS)`, `National Housing Bond Purchase / Inquiry`, `Check Inquiry`]], [`Customer Support`, [`Customer Center`, `Report a Loss`, `Voice Phishing Prevention`, `Financial Consumer Information`, `Sign Language Support`]]];
  function he({
    index: e
  }) {
    return (0, x.jsxs)(`svg`, {
      className: `global-service-art`,
      viewBox: `0 0 64 64`,
      fill: `none`,
      "aria-hidden": `true`,
      children: [(0, x.jsx)(`defs`, {
        children: (0, x.jsxs)(`linearGradient`, {
          id: `service-fill-${e}`,
          x1: `5`,
          y1: `5`,
          x2: `60`,
          y2: `60`,
          gradientUnits: `userSpaceOnUse`,
          children: [(0, x.jsx)(`stop`, {
            stopColor: [`#3cabff`, `#5ec7d3`, `#60d7aa`, `#6a91ff`][e]
          }), (0, x.jsx)(`stop`, {
            offset: `1`,
            stopColor: [`#178deb`, `#00a4b9`, `#25b18a`, `#4771ef`][e]
          })]
        })
      }), e < 2 ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`circle`, {
          cx: e === 0 ? 36 : 32,
          cy: `30`,
          r: `25`,
          fill: `url(#service-fill-${e})`
        }), (0, x.jsx)(`path`, {
          d: `M39 18c-8-5-17 0-12 6 2 3 13 2 13 9 0 8-12 10-18 5M32 12v35`,
          transform: e === 0 ? `translate(4 0)` : void 0,
          stroke: `white`,
          strokeWidth: `4.5`,
          strokeLinecap: `round`
        }), e === 0 && (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`path`, {
            d: `M4 40h19M2 46h19M10 52h14`,
            stroke: `#3dafff`,
            strokeWidth: `3`,
            strokeLinecap: `round`
          }), (0, x.jsx)(`path`, {
            d: `M5 40h10`,
            stroke: `#9bdbff`,
            strokeWidth: `2`
          })]
        })]
      }) : e === 2 ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `10`,
          y: `6`,
          width: `44`,
          height: `51`,
          rx: `9`,
          fill: `url(#service-fill-2)`
        }), (0, x.jsx)(`rect`, {
          x: `26`,
          y: `11`,
          width: `12`,
          height: `3`,
          rx: `1.5`,
          fill: `#239e7b`
        }), (0, x.jsx)(`circle`, {
          cx: `32`,
          cy: `34`,
          r: `13`,
          fill: `white`
        }), (0, x.jsx)(`path`, {
          d: `M23 30a9 9 0 1 0 15 9M27 31h13v11`,
          stroke: `#32bd91`,
          strokeWidth: `4`,
          strokeLinecap: `round`,
          strokeLinejoin: `round`
        })]
      }) : (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsx)(`rect`, {
          x: `8`,
          y: `7`,
          width: `48`,
          height: `49`,
          rx: `10`,
          fill: `url(#service-fill-3)`
        }), (0, x.jsx)(`path`, {
          d: `M17 22h12M23 16v12M37 22h12M18 37l10 10M28 37 18 47`,
          stroke: `white`,
          strokeWidth: `4`
        }), (0, x.jsx)(`path`, {
          d: `M37 40h12M37 46h12`,
          stroke: `#9db5ff`,
          strokeWidth: `4`
        })]
      })]
    });
  }
  function ge({
    country: e
  }) {
    if (e === "kr") return koreanFlag();
    return (0, x.jsxs)(`svg`, {
      className: `global-country-flag`,
      viewBox: `0 0 30 30`,
      role: `img`,
      "aria-label": {
        us: `United States`,
        id: `Indonesia`,
        ph: `Philippines`
      }[e],
      children: [(0, x.jsx)(`defs`, {
        children: (0, x.jsx)(`clipPath`, {
          id: `flag-${e}`,
          children: (0, x.jsx)(`circle`, {
            cx: `15`,
            cy: `15`,
            r: `14`
          })
        })
      }), (0, x.jsxs)(`g`, {
        clipPath: `url(#flag-${e})`,
        children: [(0, x.jsx)(`rect`, {
          width: `30`,
          height: `30`,
          fill: `#fff`
        }), e === `us` ? (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`path`, {
            d: `M0 2h30M0 6h30M0 10h30M0 14h30M0 18h30M0 22h30M0 26h30M0 30h30`,
            stroke: `#bc3043`,
            strokeWidth: `2`
          }), (0, x.jsx)(`rect`, {
            width: `16`,
            height: `16`,
            fill: `#304678`
          }), (0, x.jsx)(`path`, {
            d: `M3 3h1m3 0h1m3 0h1M5 6h1m3 0h1m3 0h1M3 9h1m3 0h1m3 0h1M5 12h1m3 0h1m3 0h1`,
            stroke: `white`,
            strokeWidth: `1.5`
          })]
        }) : e === `id` ? (0, x.jsx)(`rect`, {
          width: `30`,
          height: `15`,
          fill: `#ef2638`
        }) : (0, x.jsxs)(x.Fragment, {
          children: [(0, x.jsx)(`rect`, {
            width: `30`,
            height: `15`,
            fill: `#063eaa`
          }), (0, x.jsx)(`rect`, {
            y: `15`,
            width: `30`,
            height: `15`,
            fill: `#df2541`
          }), (0, x.jsx)(`path`, {
            d: `m0 0 21 15L0 30z`,
            fill: `white`
          }), (0, x.jsx)(`circle`, {
            cx: `7`,
            cy: `15`,
            r: `3`,
            fill: `#f6c72c`
          }), (0, x.jsx)(`path`, {
            d: `m2 5 1 1m0 18-1 1m14-10h1`,
            stroke: `#f6c72c`,
            strokeWidth: `2`
          })]
        })]
      }), (0, x.jsx)(`circle`, {
        cx: `15`,
        cy: `15`,
        r: `14`,
        fill: `none`,
        stroke: `#d9e0e8`,
        strokeWidth: `.5`
      })]
    });
  }
  const globalOutlineIcons = {
    home: "M3 10.5 12 3l9 7.5v10H3z M10 20.5v-5h4v5",
    inquiry: "M12 2.2a9.8 9.8 0 1 0 0 19.6 9.8 9.8 0 0 0 0-19.6Z M6.8 8.5l2.4 7 2.8-6 2.8 6 2.4-7 M6.3 11.6h11.4",
    transfer: "M8.5 3h7l-1.6 4c4.6 2.5 6 6.2 6 9.8 0 2.5-1.5 4.2-4 4.2H8.1c-2.5 0-4-1.7-4-4.2 0-3.6 1.4-7.3 6-9.8L8.5 3Z M14.7 11.4h-3.9a1.5 1.5 0 1 0 0 3h2.4a1.5 1.5 0 1 1 0 3H9.3 M12 10v8.8",
    menu: "M3.5 5.5h17 M3.5 12h13 M3.5 18.5h17",
    bell: "M4 18h16l-2-2.7V9a6 6 0 0 0-12 0v6.3L4 18Z M10 21a2.3 2.3 0 0 0 4 0",
    lock: "M6 9h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2Z M8 9V6a4 4 0 0 1 8 0v3 M12 14v3",
    location: "m3 5 5-2 6 2 5-2v6 M3 5v13l5-2 3 1.2 M8 3v13 M14 5v4 M20.5 14a4 4 0 1 0-8 0c0 2.5 4 6.4 4 6.4s4-3.9 4-6.4Z M16.5 14h.01",
    chat: "M7 4h12a2 2 0 0 1 2 2v8l-4-2H7a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z M3 8v11l4-2h9a2 2 0 0 0 2-2 M9 8h.01 M13 8h.01 M17 8h.01"
  };
  function _e({
    kind,
    solid = false
  }) {
    return (0, x.jsxs)("svg", {
      className: "global-outline-icon",
      viewBox: "0 0 24 24",
      fill: "none",
      stroke: "currentColor",
      strokeWidth: 1.85,
      strokeLinecap: "round",
      strokeLinejoin: "round",
      "aria-hidden": true,
      children: solid && kind === "home" ? [(0, x.jsx)("path", {
        d: "M3 10.5 12 3l9 7.5v9.4a.6.6 0 0 1-.6.6H3.6a.6.6 0 0 1-.6-.6Z",
        fill: "currentColor",
        stroke: "none"
      }), (0, x.jsx)("path", {
        d: "M12 14v3.5",
        stroke: "#fff"
      })] : (0, x.jsx)("path", {
        d: globalOutlineIcons[kind] ?? globalOutlineIcons.menu
      })
    });
  }
  function koreanFlag() {
    return (0, x.jsx)("img", {
      className: "global-country-flag global-country-flag-kr",
      src: new URL("./taegeukgi.png", import.meta.url).href,
      alt: ""
    });
  }
  const globalKoreanLabels = {
    "Change language": "언어 변경",
    "Home": "홈",
    "Close menu": "메뉴 닫기",
    "Profile": "마이페이지",
    "Log out ›": "로그아웃 ›",
    "Certificate Center": "인증/보안",
    "Branch Locator": "영업점찾기",
    "Customer Service": "고객센터",
    "Search services": "서비스 검색",
    "Search menus and services": "메뉴 및 서비스 검색",
    "No services found.": "검색 결과가 없어요.",
    "Notifications": "알림",
    "Easy and fast, International Transfer ": "빠르고 편한 송금하기",
    "Sample exchange rates": "예시 환율",
    "Sample rates for preview": "체험 화면의 예시 환율",
    "Global Quick Transfer": "글로벌 퀵송금",
    "International Transfer": "해외송금",
    "Mobile MoneyGram": "모바일 머니그램",
    "Currency Converter": "환율계산기",
    "Peace of mind for weather-affected working days": "날씨로 일을 쉬는 날에도 든든하게",
    "WONDAY INSURANCE": "우리 WON데이 보험",
    "Inquiry": "계좌",
    "Transfer": "송금",
    "Menu": "메뉴",
    "Close": "닫기",
    "Confirm": "확인",
    "No actual banking transactions are connected.": "실제 금융 거래는 이루어지지 않아요."
  };
  const globalKoreanServices = [["생활편의", ["우리 WON데이 보험", "외국인 구인/구직 정보 조회", "유학생 커뮤니티", "TOPIK", "외국인 보험 조회", "금융콘텐츠", "출국만기보험금 지급신청", "외국인등록증 등기우편배송 조회", "이벤트", "제휴혜택"]], ["조회", ["전체계좌 조회", "다른은행 계좌조회"]], ["이체", ["즉시/예약이체", "이체/예약이체결과조회", "출금계좌 등록", "이체한도 변경", "자동이체 등록/관리", "자동이체 출금결과 조회"]], ["외화이체", ["우리은행으로 외화이체", "다른은행으로 외화이체", "외화이체내역조회"]], ["해외송금", ["해외송금", "우리글로벌퀵송금", "모바일 머니그램", "우리은련퀵송금", "거래외국환은행지정", "다이렉트 송금정보변경", "우리ONE해외송금", "캄보디아WING송금", "나의 송금내역조회"]], ["환율조회", ["환율조회", "환율계산기"]], ["상품", ["상품몰"]], ["설정", ["마이페이지", "알림", "설정"]]];
  const globalEnglishServices = me.map(([name, items], index) => [name, index === 0 ? [items[0], "Job Information for Foreign Residents", ...items.slice(1)] : items]);
  function globalMenuMatches(item, group, query) {
    const needle = query.trim().toLowerCase();
    return item.toLowerCase().includes(needle) || group.toLowerCase().includes(needle);
  }
  function isGlobalInsurance(item) {
    return item === "Woori WONday Insurance" || item === "우리 WON데이 보험";
  }
  function isGlobalJobs(item) {
    return item === "Job Information for Foreign Residents" || item === "외국인 구인/구직 정보 조회";
  }
  const GlobalJobsScreen = createGlobalJobsScreen(x.jsx, y.useState);
  function GlobalHome({
    name: e,
    onLogout: t,
    language,
    onLanguageChange
  }) {
    let [n, r] = (0, y.useState)(!1),
      [i, a] = (0, y.useState)(``),
      [o, s] = (0, y.useState)(``),
      c = (0, y.useRef)(null),
      [l, u] = (0, y.useState)(!1),
      korean = language === `한국어`,
      [showLanguage, setShowLanguage] = (0, y.useState)(!1),
      [showJobs, setShowJobs] = (0, y.useState)(!1),
      label = text => korean ? globalKoreanLabels[text] ?? text : text,
      groups = korean ? globalKoreanServices : globalEnglishServices,
      d = e => {
        if (isGlobalJobs(e)) {
          setShowJobs(!0);
          return;
        }
        e === `Transfer History` || e === `Inquiry` || e === `이체/예약이체결과조회` || e === `외화이체내역조회` || e === `나의 송금내역조회` ? u(!0) : isGlobalInsurance(e) ? window.parent.postMessage({
          type: `wonday:open-insurance`,
          english: !korean
        }, window.location.origin) : a(label(e));
      };
    const languageButton = (0, x.jsxs)(`button`, {
      className: `global-language`,
      onClick: () => setShowLanguage(!0),
      "aria-label": label(`Change language`),
      "aria-haspopup": `dialog`,
      children: [(0, x.jsx)(ge, {
        country: korean ? "kr" : "us"
      }), korean ? "KO" : "EN"]
    });
    return showJobs ? (0, x.jsx)(GlobalJobsScreen, {
      korean,
      onBack: () => setShowJobs(!1)
    }) : l ? (0, x.jsx)(TransferHistory, {
      english: !korean,
      onClose: () => u(!1)
    }) : (0, x.jsxs)(`div`, {
      className: `global-home`,
      lang: korean ? `ko` : `en`,
      children: [n ? (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsxs)(`header`, {
          className: `global-menu-header`,
          children: [languageButton, (0, x.jsx)(`button`, {
            "aria-label": label(`Home`),
            onClick: () => r(!1),
            children: (0, x.jsx)(_e, {
              kind: `home`
            })
          }), (0, x.jsx)(`button`, {
            className: `global-menu-close`,
            "aria-label": label(`Close menu`),
            onClick: () => r(!1),
            children: `×`
          })]
        }), (0, x.jsxs)(`div`, {
          className: `global-menu-scroll`,
          children: [(0, x.jsxs)(`div`, {
            className: `global-menu-account`,
            children: [(0, x.jsx)(`button`, {
              onClick: () => d(`Profile`),
              children: e
            }), (0, x.jsx)(`button`, {
              onClick: t,
              children: label(`Log out ›`)
            })]
          }), (0, x.jsx)(`div`, {
            className: `global-menu-quick`,
            children: [[`lock`, `Certificate Center`], [`location`, `Branch Locator`], [`chat`, `Customer Service`]].map(([e, t]) => (0, x.jsxs)(`button`, {
              onClick: () => d(t),
              children: [(0, x.jsx)(_e, {
                kind: e
              }), (0, x.jsx)(`span`, {
                children: label(t)
              })]
            }, t))
          }), (0, x.jsxs)(`label`, {
            className: `global-menu-search`,
            children: [(0, x.jsx)(`span`, {
              children: `⌕`
            }), (0, x.jsx)(`input`, {
              "aria-label": label(`Search services`),
              placeholder: label(`Search menus and services`),
              value: o,
              onChange: e => s(e.target.value)
            })]
          }), groups.map(([n, items], t) => {
            let a = items.filter(e => globalMenuMatches(e, n, o));
            return a.length ? (0, x.jsxs)(`section`, {
              className: `global-services-section`,
              children: [(0, x.jsxs)(`h2`, {
                children: [(0, x.jsx)(`span`, {
                  children: t === 0 ? `✓` : t === 1 ? `₩` : t === 3 ? `◎` : `▧`
                }), n]
              }), a.map(e => (0, x.jsxs)(`button`, {
                className: isGlobalInsurance(e) ? `global-insurance-link` : isGlobalJobs(e) ? `global-insurance-link global-job-info-link` : ``,
                onClick: () => d(e),
                children: [isGlobalJobs(e) && (0, x.jsx)(_e, {
                  kind: `inquiry`
                }), isGlobalInsurance(e) && (0, x.jsx)(`img`, {
                  src: C,
                  alt: `Woori`
                }), (0, x.jsx)(`span`, {
                  children: e
                }), (isGlobalInsurance(e) || isGlobalJobs(e)) && (0, x.jsx)(`b`, {
                  children: `›`
                })]
              }, e))]
            }, n) : null;
          }), !groups.some(([name, items]) => items.some(item => globalMenuMatches(item, name, o))) && (0, x.jsx)(`p`, {
            className: `global-no-results`,
            children: label(`No services found.`)
          })]
        })]
      }) : (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsxs)(`div`, {
          className: `global-home-scroll`,
          ref: c,
          children: [(0, x.jsxs)(`section`, {
            className: `global-home-hero`,
            children: [(0, x.jsxs)(`div`, {
              className: `global-home-greeting`,
              children: [(0, x.jsxs)(`button`, {
                onClick: () => d(`Profile`),
                children: korean ? `${e}님, 간편하게 송금해 보세요` : [e, `,`, (0, x.jsx)(`br`, {}), `Send money with ease`]
              }), (0, x.jsxs)(`div`, {
                className: `global-home-greeting-actions`,
                children: [languageButton, (0, x.jsx)(`button`, {
                  "aria-label": label(`Notifications`),
                  onClick: () => d(`Notifications`),
                  children: (0, x.jsx)(_e, {
                    kind: `bell`
                  })
                })]
              })]
            }), (0, x.jsxs)(`div`, {
              className: `global-original-characters`,
              "aria-hidden": `true`,
              children: [(0, x.jsx)(`img`, {
                src: pe,
                alt: ``
              }), (0, x.jsx)(`div`, {
                className: `global-window-snow`,
                children: Array.from({
                  length: 12
                }, (e, t) => (0, x.jsx)(`i`, {
                  style: {
                    left: `${7 + t * 23 % 88}%`,
                    animationDelay: `-${t * .63}s`,
                    animationDuration: `${3.5 + t % 4 * .7}s`,
                    width: t % 3 == 0 ? 4 : 2,
                    height: t % 3 == 0 ? 4 : 2
                  }
                }, t))
              })]
            }), (0, x.jsxs)(`button`, {
              className: `global-transfer-banner`,
              onClick: () => d(`International Transfer`),
              children: [label(`Easy and fast, International Transfer `), (0, x.jsx)(`b`, {
                children: `›`
              })]
            })]
          }), (0, x.jsxs)(`div`, {
            className: `global-rates`,
            "aria-label": label(`Sample exchange rates`),
            children: [(0, x.jsxs)(`span`, {
              children: [(0, x.jsx)(ge, {
                country: `us`
              }), ` USD `, (0, x.jsx)(`b`, {
                children: `1,342.8`
              })]
            }), (0, x.jsxs)(`span`, {
              children: [(0, x.jsx)(ge, {
                country: `id`
              }), ` IDR `, (0, x.jsx)(`b`, {
                children: `7.36`
              })]
            }), (0, x.jsxs)(`span`, {
              children: [(0, x.jsx)(ge, {
                country: `ph`
              }), ` PHP `, (0, x.jsx)(`b`, {
                children: `21.11`
              })]
            })]
          }), (0, x.jsx)(`small`, {
            className: `global-rate-note`,
            children: label(`Sample rates for preview`)
          }), (0, x.jsx)(`div`, {
            className: `global-home-tiles`,
            children: [`Global Quick Transfer`, `International Transfer`, `Mobile MoneyGram`, `Currency Converter`].map((e, t) => (0, x.jsxs)(`button`, {
              onClick: () => d(e),
              children: [(0, x.jsx)(he, {
                index: t
              }), (0, x.jsx)(`strong`, {
                children: label(e)
              })]
            }, e))
          }), (0, x.jsxs)(`button`, {
            className: `global-certificate-banner`,
            onClick: () => d(`Woori WONday Insurance`),
            children: [(0, x.jsx)(`span`, {
              children: label(`Peace of mind for weather-affected working days`)
            }), (0, x.jsx)(`strong`, {
              children: label(`WONDAY INSURANCE`)
            }), (0, x.jsxs)(`svg`, {
              className: `global-certificate-shield`,
              viewBox: `0 0 90 105`,
              fill: `none`,
              "aria-hidden": `true`,
              children: [(0, x.jsxs)(`defs`, {
                children: [(0, x.jsxs)(`linearGradient`, {
                  id: `certificate-metal`,
                  x1: `0`,
                  y1: `0`,
                  x2: `90`,
                  y2: `105`,
                  children: [(0, x.jsx)(`stop`, {
                    stopColor: `#e5edfa`
                  }), (0, x.jsx)(`stop`, {
                    offset: `.3`,
                    stopColor: `#96acc9`
                  }), (0, x.jsx)(`stop`, {
                    offset: `.5`,
                    stopColor: `#fff`
                  }), (0, x.jsx)(`stop`, {
                    offset: `.75`,
                    stopColor: `#b9cce4`
                  }), (0, x.jsx)(`stop`, {
                    offset: `1`,
                    stopColor: `#718eb7`
                  })]
                }), (0, x.jsxs)(`linearGradient`, {
                  id: `certificate-blue`,
                  x1: `10`,
                  y1: `15`,
                  x2: `80`,
                  y2: `100`,
                  children: [(0, x.jsx)(`stop`, {
                    stopColor: `#61d3ff`
                  }), (0, x.jsx)(`stop`, {
                    offset: `.5`,
                    stopColor: `#39b0fa`
                  }), (0, x.jsx)(`stop`, {
                    offset: `1`,
                    stopColor: `#2274e9`
                  })]
                })]
              }), (0, x.jsx)(`path`, {
                d: `m45 4 34 10 6 11-4 36c-2 20-18 33-36 41C27 94 11 81 9 61L5 25l6-11z`,
                fill: `url(#certificate-metal)`
              }), (0, x.jsx)(`path`, {
                d: `m44 10 31 10 4 8-4 32c-2 17-15 29-31 36-16-7-29-19-31-36L9 28l4-8z`,
                fill: `url(#certificate-blue)`,
                stroke: `#84deff`,
                strokeWidth: `2`
              }), (0, x.jsx)(`path`, {
                d: `m26 50 13 14 25-26`,
                stroke: `#1b7ad4`,
                strokeOpacity: `.5`,
                strokeWidth: `12`,
                strokeLinecap: `round`,
                strokeLinejoin: `round`,
                transform: `translate(0 3)`
              }), (0, x.jsx)(`path`, {
                d: `m26 50 13 14 25-26`,
                stroke: `white`,
                strokeWidth: `10`,
                strokeLinecap: `round`,
                strokeLinejoin: `round`
              })]
            })]
          })]
        }), (0, x.jsx)(`nav`, {
          className: `global-home-nav`,
          children: [(0, x.jsx)("div", {
            id: "global-nav-hint",
            className: "global-nav-hint",
            role: "tooltip",
            children: korean ? "하단의 ‘계좌’와 ‘메뉴’를 눌러 열 수 있어요." : "Select Inquiry or Menu in the bottom bar to open it."
          }), ...[[`home`, `Home`], [`inquiry`, `Inquiry`], [`transfer`, `Transfer`], [`menu`, `Menu`]].map(([e, t]) => (0, x.jsxs)(`button`, {
            className: t === `Home` ? `active` : t === `Menu` ? `global-bottom-menu-invite` : t === `Inquiry` ? `global-inquiry-link` : ``,
            "aria-describedby": e === "home" || e === "transfer" ? "global-nav-hint" : undefined,
            onClick: () => {
              t === `Menu` ? r(!0) : t === `Home` ? c.current?.scrollTo({
                top: 0,
                behavior: `smooth`
              }) : d(t);
            },
            children: [(0, x.jsx)(_e, {
              kind: e,
              solid: e === "home"
            }), (0, x.jsx)(`span`, {
              children: label(t)
            })]
          }, t))]
        })]
      }), showLanguage && (0, x.jsx)(`div`, {
        className: `global-home-notice-shade`,
        onClick: () => setShowLanguage(!1),
        children: (0, x.jsxs)(`section`, {
          role: `dialog`,
          "aria-modal": !0,
          "aria-label": label(`Change language`),
          onClick: event => event.stopPropagation(),
          onKeyDown: event => {
            if (event.key === `Escape`) setShowLanguage(!1);
          },
          children: [(0, x.jsx)(`button`, {
            className: `global-notice-close`,
            "aria-label": label(`Close`),
            onClick: () => setShowLanguage(!1),
            children: `×`
          }), (0, x.jsx)(`h2`, {
            children: label(`Change language`)
          }), ...[`English`, `한국어`].map(option => (0, x.jsx)(`button`, {
            type: `button`,
            className: `global-notice-confirm global-language-option`,
            lang: option === `한국어` ? `ko` : `en`,
            "aria-pressed": option === language,
            autoFocus: option === language,
            onClick: () => {
              onLanguageChange(option);
              s(``);
              setShowLanguage(!1);
            },
            children: option
          }, option))]
        })
      }), i && (0, x.jsx)(`div`, {
        className: `global-home-notice-shade`,
        onClick: () => a(``),
        children: (0, x.jsxs)(`section`, {
          role: `dialog`,
          "aria-modal": `true`,
          "aria-label": i,
          onClick: e => e.stopPropagation(),
          children: [(0, x.jsx)(`button`, {
            className: `global-notice-close`,
            "aria-label": label(`Close`),
            onClick: () => a(``),
            children: `×`
          }), (0, x.jsx)(`h2`, {
            children: i
          }), (0, x.jsxs)(`p`, {
            children: [korean ? `${e}님, 체험 화면입니다.` : [e, `, this is a preview.`], (0, x.jsx)(`br`, {}), label(`No actual banking transactions are connected.`)]
          }), (0, x.jsx)(`button`, {
            className: `global-notice-confirm`,
            autoFocus: !0,
            onClick: () => a(``),
            children: label(`Confirm`)
          })]
        })
      })]
    });
  }
  var ye = new URL(`./won-global-icon-C8vmaUi6.png`, import.meta.url).href,
    be = [[`Hello`, `English`], [`안녕하세요`, `한국어`], [`您好`, `中文`], [`こんにちは`, `日本語`], [`Xin chào`, `Tiếng Việt`], [`Сайн уу`, `Монгол`], [`Halo`, `Indonesia`], [`สวัสดีค่ะ`, `ไทย`], [`Kamusta`, `Filipino`], [`Здравствуйте`, `Русский`], [`नमस्कार`, `नेपाली भाषा`], [`Salom`, `O‘zbek tili`]],
    xe = [`MO Verification Terms of Service`, `Consent to Collection and Use of Personal Information for MO Verification`],
    k = [`Consent to the Service Terms and Conditions`, `Consent to the Collection and Use of Personal information`, `Consent to the Processing of Unique Identification Information`, `Identification Service`];
  const globalRegistrationKorean = {
    "Enter your identity details.": "본인인증 정보를 입력해 주세요.",
    "Enter the first six digits and one digit after the hyphen.": "앞 6자리와 하이픈 뒤 첫 1자리를 입력해 주세요.",
    "MO Verification Terms of Service": "MO인증 서비스 이용약관",
    "Consent to Collection and Use of Personal Information for MO Verification": "MO인증 개인정보 수집·이용 동의",
    "Consent to the Service Terms and Conditions": "서비스 이용약관 동의",
    "Consent to the Collection and Use of Personal information": "개인정보 수집·이용 동의",
    "Consent to the Processing of Unique Identification Information": "고유식별정보 처리 동의",
    "Identification Service": "본인확인 서비스",
    "[Required] Agree to All": "[필수] 전체 동의",
    "[Required] ": "[필수] ",
    "Agree to all": "전체 동의",
    "Identity verification": "본인인증",
    "Agree to the Terms and Conditions": "약관 동의",
    "Back": "뒤로",
    "Close": "닫기",
    "Auto preview · 1 second per screen": "자동 체험 중 · 화면마다 1초",
    "Try registration with sample details": "예시 정보로 가입을 체험해 보세요",
    "Pause": "일시 정지",
    "Auto-fill & continue": "자동 입력하고 계속하기",
    "UI preview · Sample terms": "화면 체험 · 예시 약관",
    "Article 1 (Purpose)": "제1조 (목적)",
    "Article 2 (Definitions)": "제2조 (용어의 정의)",
    "These sample terms explain the identity verification preview. Information entered in this experience is not sent to a verification provider. No real identity verification is performed.": "본인인증 체험 화면에 대한 예시 약관입니다. 입력 정보는 인증기관에 전달되지 않으며, 실제 본인인증은 이루어지지 않습니다.",
    "Use sample information to explore the registration screens. Your name, mobile number and registration details remain in this screen only and are not saved or transmitted.": "예시 정보로 등록 화면을 체험해 주세요. 입력한 이름, 휴대전화번호, 등록번호는 저장되거나 전송되지 않습니다.",
    "Please send the verification code entered to verify your identity.": "본인 확인을 위해 인증 문자를 보내 주세요.",
    "Send verification message": "인증 문자 보내기",
    "• Please note that depending on your mobile plan, you may be charged for sending a text message.": "• 통신 요금제에 따라 문자 발송 비용이 발생할 수 있습니다.",
    "Full name": "이름",
    "Mobile Phone Number": "휴대전화번호",
    "Alien registration number / Resident Registration Number": "외국인등록번호 / 주민등록번호",
    "6-digit date of birth": "생년월일 6자리",
    "First digit after the hyphen": "하이픈 뒤 첫 번째 숫자",
    "Preview only. Use sample details; no information is submitted.": "체험 화면입니다. 예시 정보를 사용해 주세요. 입력 정보는 전송되지 않습니다.",
    "Please agree to the required items for mobile identity verification.": "휴대전화 본인인증을 위한 필수 약관에 동의해 주세요.",
    "Registration complete": "가입 완료",
    "Login ›": "자동 로그인 ›",
    "Send message": "문자 보내기",
    "Next": "다음",
    "Confirm": "확인",
    "Verification message preview": "인증 문자 미리보기",
    "New Message": "새 메시지",
    "Close message": "메시지 닫기",
    "To: ": "받는 사람: ",
    "Woori Bank · Preview": "우리은행 · 미리보기",
    "[Woori Bank] Verification message": "[우리은행] 인증 문자",
    "Message preview only. No SMS will be sent.": "미리보기입니다. 실제 문자 메시지는 발송되지 않습니다.",
    "Send · Continue": "보내고 계속하기"
  };
  function GlobalRegistration() {
    let [e, t] = (0, y.useState)(0),
      [n, r] = (0, y.useState)(`English`),
      [i, a] = (0, y.useState)(``),
      [o, s] = (0, y.useState)(``),
      [c, l] = (0, y.useState)(``),
      [u, d] = (0, y.useState)(``),
      [f, p] = (0, y.useState)([!1, !1]),
      [m, h] = (0, y.useState)([!1, !1, !1, !1]),
      [g, _] = (0, y.useState)(null),
      [v, b] = (0, y.useState)(0),
      [S, ee] = (0, y.useState)(`NICE`),
      [te, C] = (0, y.useState)(!1),
      [w, T] = (0, y.useState)(!1),
      [ne, E] = (0, y.useState)(!1),
      re = (0, y.useRef)(null),
      D = n === `한국어`,
      localize = text => D ? globalRegistrationKorean[text] ?? text : text;
    const registrationSuffix = (0, y.useRef)(null);
    const mobileComplete = /^01\d{8,9}$/.test(o);
    const registrationNumberComplete = c.length === 6 && u.length === 1;
    const nameComplete = Boolean(i.trim());
    const registrationReady = nameComplete && registrationNumberComplete && mobileComplete;
    function pasteRegistrationNumber(event) {
      const digits = event.clipboardData.getData("text").replace(/\D/g, "");
      if (digits.length <= 6) return;
      event.preventDefault();
      l(digits.slice(0, 6));
      d(digits[6]);
      registrationSuffix.current?.focus();
    }
    (0, y.useEffect)(() => {
      if (!ne || w || g || e < 3 || e > 6) return;
      let n = [],
        r = (e, t) => {
          n.push(() => t(``));
          for (let r = 1; r <= e.length; r++) n.push(() => t(e.slice(0, r)));
        };
      if (e === 3 && !te) n.push(() => p([!1, !1]), () => p([!0, !1]), () => p([!0, !0]));else if (e === 5) r(`Alex Kim`, a), r(`950101`, l), r(`5`, d), r(`01000000000`, s);else if (e === 6) {
        n.push(() => h([!1, !1, !1, !1]));
        for (let e = 0; e < 4; e++) n.push(() => h([0, 1, 2, 3].map(t => t <= e)));
      }
      let i = n.map((e, t) => window.setTimeout(e, 100 + t / Math.max(1, n.length) * 650)),
        o = window.setTimeout(() => {
          e === 3 && !te ? C(!0) : te ? (C(!1), t(5)) : t(e => e + 1);
        }, 1e3);
      return () => {
        i.forEach(window.clearTimeout), window.clearTimeout(o);
      };
    }, [ne, e, te, g, w]), (0, y.useEffect)(() => {
      re.current?.scrollTo(0, 0);
    }, [e, g, v, S]), (0, y.useEffect)(() => {
      if (e !== 7) return;
      let t = window.setTimeout(() => T(!0), 1e3);
      return () => window.clearTimeout(t);
    }, [e]);
    let ie = () => t(e => e + 1),
      ae = (e, t) => {
        _(e), b(t), ee(`NICE`);
      };
    if (w) return (0, x.jsx)(GlobalHome, {
      name: i || (D ? `고객` : `Global Customer`),
      language: D ? `한국어` : `English`,
      onLanguageChange: r,
      onLogout: () => {
        E(!1), T(!1), t(2);
      }
    });
    let oe = g === `mo` ? xe.map(localize) : k.map(localize),
      se = e => {
        let t = e === `mo` ? xe.map(localize) : k.map(localize),
          n = e === `mo` ? f : m,
          r = e === `mo` ? p : h;
        return (0, x.jsxs)(`div`, {
          className: `global-checks`,
          children: [(0, x.jsxs)(`label`, {
            className: `global-agree-all`,
            children: [(0, x.jsx)(`input`, {
              type: `checkbox`,
              checked: n.every(Boolean),
              onChange: e => r(t.map(() => e.target.checked))
            }), (0, x.jsx)(`i`, {
              className: `global-check-mark`,
              "aria-hidden": `true`
            }), (0, x.jsx)(`span`, {
              children: e === `mo` ? localize(`[Required] Agree to All`) : localize(`Agree to all`)
            })]
          }), t.map((t, i) => (0, x.jsxs)(`div`, {
            className: `global-check-row`,
            children: [(0, x.jsxs)(`label`, {
              children: [(0, x.jsx)(`input`, {
                type: `checkbox`,
                checked: n[i],
                onChange: e => r(n.map((t, n) => n === i ? e.target.checked : t))
              }), (0, x.jsx)(`i`, {
                className: `global-check-mark`,
                "aria-hidden": `true`
              }), (0, x.jsx)(`span`, {
                children: t
              })]
            }), (0, x.jsx)(`button`, {
              "aria-label": D ? `${t} 자세히 보기` : `Read ${t}`,
              onClick: () => ae(e, i),
              children: `›`
            })]
          }, t))]
        });
      },
      O = e === 0 ? `앱 접근 권한 안내` : e === 1 ? `시작하기` : e === 2 ? D ? `시작하기` : `Start` : localize(`Identity verification`);
    return g && (O = localize(`Agree to the Terms and Conditions`)), (0, x.jsxs)(`div`, {
      className: `global-registration`,
      lang: e < 2 || D ? `ko` : `en`,
      children: [(0, x.jsxs)(`header`, {
        className: `global-header`,
        children: [e > 1 && !g && (0, x.jsx)(`button`, {
          className: `global-back`,
          "aria-label": localize(`Back`),
          onClick: () => t(e === 5 ? 3 : e - 1),
          children: `‹`
        }), (0, x.jsx)(`span`, {
          children: O
        }), (g || e > 2) && (0, x.jsx)(`button`, {
          className: `global-close`,
          "aria-label": localize(`Close`),
          onClick: () => g ? _(null) : t(2),
          children: `×`
        })]
      }), g && (0, x.jsxs)(x.Fragment, {
        children: [(0, x.jsxs)(`div`, {
          className: `global-term-caption`,
          children: [(0, x.jsxs)(`span`, {
            children: [localize(`[Required] `), oe[v]]
          }), (0, x.jsxs)(`b`, {
            children: [v + 1, ` `, (0, x.jsxs)(`em`, {
              children: [`/ `, oe.length]
            })]
          })]
        }), g === `mobile` && (0, x.jsx)(`div`, {
          className: `global-provider`,
          children: [`NICE`, `KCB`].map(e => (0, x.jsx)(`button`, {
            className: S === e ? `active` : ``,
            onClick: () => ee(e),
            children: e
          }, e))
        })]
      }), !g && e >= 2 && e < 7 && (0, x.jsxs)(`div`, {
        className: `global-auto-preview`,
        children: [(0, x.jsx)(`span`, {
          children: ne ? localize(`Auto preview · 1 second per screen`) : localize(`Try registration with sample details`)
        }), (0, x.jsx)(`button`, {
          type: `button`,
          "aria-pressed": ne,
          onClick: () => {
            E(e => !e), e === 2 && t(3);
          },
          children: ne ? localize(`Pause`) : localize(`Auto-fill & continue`)
        })]
      }), (0, x.jsx)(`div`, {
        className: `global-content`,
        ref: re,
        children: g ? (0, x.jsxs)(`article`, {
          className: `global-terms ${S === `KCB` ? `serif` : ``}`,
          children: [(0, x.jsx)(`small`, {
            children: localize(`UI preview · Sample terms`)
          }), (0, x.jsx)(`h1`, {
            children: g === `mo` ? v === 0 ? `MO인증 서비스 이용약관` : `MO인증 개인정보 수집·이용 동의` : v === 0 ? D ? `${S} 본인확인 서비스 이용약관` : `Terms and Conditions of Identity Verification Service of ${S}` : oe[v]
          }), (0, x.jsx)(`h2`, {
            children: g === `mo` ? `제1조 (목적)` : localize(`Article 1 (Purpose)`)
          }), (0, x.jsx)(`p`, {
            children: g === `mo` ? `휴대전화 소지 확인 및 인증 절차의 화면 구성을 확인하기 위한 체험용 약관입니다. 실제 약관 동의나 문자 발송은 이루어지지 않습니다.` : localize(`These sample terms explain the identity verification preview. Information entered in this experience is not sent to a verification provider. No real identity verification is performed.`)
          }), (0, x.jsx)(`h2`, {
            children: g === `mo` ? `제2조 (이용 안내)` : localize(`Article 2 (Definitions)`)
          }), (0, x.jsx)(`p`, {
            children: g === `mo` ? `체험 화면에서는 가상 정보만 사용해 주세요. 입력한 전화번호와 등록번호는 서버에 전송하거나 저장하지 않습니다.` : localize(`Use sample information to explore the registration screens. Your name, mobile number and registration details remain in this screen only and are not saved or transmitted.`)
          }), (0, x.jsxs)(`div`, {
            className: `global-term-paging`,
            children: [(0, x.jsx)(`button`, {
              disabled: v === 0,
              onClick: () => b(v - 1),
              children: `‹`
            }), (0, x.jsx)(`button`, {
              disabled: v === oe.length - 1,
              onClick: () => b(v + 1),
              children: `›`
            })]
          })]
        }) : (0, x.jsxs)(x.Fragment, {
          children: [e === 0 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: `선택 권한`
            }), (0, x.jsx)(`div`, {
              className: `global-permissions`,
              children: [[`camera`, `카메라`, `신분증 촬영, 서류제출 등에 사용`], [`photo`, `사진`, `이체확인증 저장 등에 사용`], [`location`, `위치`, `가까운 영업점 찾기 등에 사용`]].map(([e, t, n]) => (0, x.jsxs)(`div`, {
                children: [(0, x.jsx)(`svg`, {
                  viewBox: `0 0 48 48`,
                  fill: `none`,
                  stroke: `#182027`,
                  strokeWidth: `2.4`,
                  children: e === `camera` ? (0, x.jsxs)(x.Fragment, {
                    children: [(0, x.jsx)(`path`, {
                      d: `M6 14h8l4-6h12l4 6h8v26H6z`
                    }), (0, x.jsx)(`circle`, {
                      cx: `24`,
                      cy: `26`,
                      r: `8`,
                      stroke: `#39a8ff`,
                      strokeWidth: `4`
                    })]
                  }) : e === `photo` ? (0, x.jsxs)(x.Fragment, {
                    children: [(0, x.jsx)(`rect`, {
                      x: `7`,
                      y: `6`,
                      width: `34`,
                      height: `32`,
                      rx: `4`
                    }), (0, x.jsx)(`path`, {
                      d: `m10 33 10-11 7 7 5-5 7 9`,
                      fill: `#39a8ff`,
                      stroke: `none`
                    }), (0, x.jsx)(`circle`, {
                      cx: `32`,
                      cy: `15`,
                      r: `3`,
                      fill: `#8bd0ff`,
                      stroke: `none`
                    })]
                  }) : (0, x.jsxs)(x.Fragment, {
                    children: [(0, x.jsx)(`path`, {
                      d: `M24 43S8 28 8 18a16 16 0 0 1 32 0c0 10-16 25-16 25Z`
                    }), (0, x.jsx)(`circle`, {
                      cx: `24`,
                      cy: `18`,
                      r: `6`,
                      fill: `#39a8ff`,
                      stroke: `none`
                    })]
                  })
                }), (0, x.jsxs)(`div`, {
                  children: [(0, x.jsx)(`strong`, {
                    children: t
                  }), (0, x.jsx)(`p`, {
                    children: n
                  })]
                })]
              }, e))
            })]
          }), e === 1 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: `언어를 선택해 주세요`
            }), (0, x.jsx)(`p`, {
              className: `global-subtitle`,
              children: `Please select a language`
            }), (0, x.jsx)(`div`, {
              className: `global-languages`,
              children: be.map(([e, t]) => (0, x.jsxs)(`button`, {
                disabled: t !== "English" && t !== "한국어",
                onClick: () => {
                  r(t), ie();
                },
                children: [(0, x.jsx)(`span`, {
                  children: e
                }), ` `, t]
              }, t))
            })]
          }), e === 2 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: D ? `만나서 반가워요.` : `Nice to meet you.`
            }), (0, x.jsx)(`p`, {
              className: `global-subtitle global-welcome-subtitle`,
              children: D ? `우리WON글로벌과 편리한 금융생활을 시작하세요.` : `Start a convenient financial life with Woori WON Global.`
            }), (0, x.jsx)(`div`, {
              className: `global-welcome-art`,
              "aria-hidden": `true`,
              children: [[`coin`, `bank`, `transfer`, `globe`], [`globe`, `won`, `plane`, `coin`]].map((e, t) => (0, x.jsx)(`div`, {
                className: `global-icon-row global-icon-row-${t}`,
                children: (0, x.jsx)(`div`, {
                  className: `global-icon-track`,
                  children: [0, 1].map(t => (0, x.jsx)(`div`, {
                    className: `global-icon-set`,
                    children: e.map((e, t) => (0, x.jsx)(`span`, {
                      children: (0, x.jsx)(fe, {
                        kind: e
                      })
                    }, t))
                  }, t))
                })
              }, t))
            })]
          }), e === 3 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: localize(`Please send the verification code entered to verify your identity.`)
            }), (0, x.jsxs)(`div`, {
              className: `global-message-art`,
              "aria-hidden": `true`,
              children: [(0, x.jsxs)(`div`, {
                className: `global-art-phone`,
                children: [(0, x.jsx)(`i`, {}), (0, x.jsx)(`small`, {
                  children: localize(`Send verification message`)
                }), (0, x.jsxs)(`div`, {
                  children: [(0, x.jsx)(`img`, {
                    src: ye,
                    alt: ``
                  }), (0, x.jsxs)(`span`, {
                    children: [`━━━━`, (0, x.jsx)(`br`, {}), `━━━`]
                  })]
                })]
              }), (0, x.jsx)(`b`, {
                children: (0, x.jsx)(`svg`, {
                  viewBox: `0 0 32 32`,
                  fill: `none`,
                  stroke: `currentColor`,
                  strokeWidth: `3.6`,
                  strokeLinecap: `round`,
                  strokeLinejoin: `round`,
                  children: (0, x.jsx)(`path`, {
                    d: `M6 16h20M18 8l8 8-8 8`
                  })
                })
              })]
            }), se(`mo`), (0, x.jsx)(`p`, {
              className: `global-note`,
              children: localize(`• Please note that depending on your mobile plan, you may be charged for sending a text message.`)
            })]
          }), e === 5 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: localize(`Enter your identity details.`)
            }), (0, x.jsxs)(`label`, {
              className: `global-field`,
              children: [localize(`Full name`), (0, x.jsx)(`input`, {
                value: i,
                onChange: e => a(e.target.value),
                autoComplete: `off`
              })]
            }), nameComplete && (0, x.jsxs)(`div`, {
              className: `global-field`,
              children: [(0, x.jsx)(`span`, {
                children: localize(`Alien registration number / Resident Registration Number`)
              }), (0, x.jsxs)(`div`, {
                className: `global-registration-number`,
                onPaste: pasteRegistrationNumber,
                children: [(0, x.jsx)(`input`, {
                  "aria-label": localize(`6-digit date of birth`),
                  inputMode: `numeric`,
                  autoComplete: `off`,
                  maxLength: 6,
                  value: c,
                  onChange: event => {
                    const digits = event.target.value.replace(/\D/g, ``).slice(0, 6);
                    l(digits);
                    if (c.length < 6 && digits.length === 6) registrationSuffix.current?.focus();
                  },
                  placeholder: localize(`6-digit date of birth`),
                  "aria-describedby": "global-registration-hint"
                }), (0, x.jsx)(`span`, {
                  children: `−`
                }), (0, x.jsxs)("div", {
                  className: "global-registration-suffix",
                  children: [(0, x.jsx)(`input`, {
                    "aria-label": localize(`First digit after the hyphen`),
                    inputMode: `numeric`,
                    type: `password`,
                    maxLength: 1,
                    value: u,
                    ref: registrationSuffix,
                    placeholder: "0",
                    "aria-describedby": "global-registration-hint",
                    onChange: e => d(e.target.value.replace(/\D/g, ``).slice(0, 1))
                  }), (0, x.jsx)(`span`, {
                    className: `global-mask`,
                    "aria-hidden": true,
                    children: `******`
                  })]
                })]
              }), (0, x.jsx)(`small`, {
                className: "global-registration-hint",
                id: "global-registration-hint",
                children: localize("Enter the first six digits and one digit after the hyphen.")
              })]
            }), nameComplete && registrationNumberComplete && (0, x.jsxs)(`label`, {
              className: `global-field`,
              children: [localize(`Mobile Phone Number`), (0, x.jsx)(`input`, {
                type: `tel`,
                inputMode: `tel`,
                autoComplete: `off`,
                value: o,
                onChange: e => s(e.target.value.replace(/\D/g, ``).slice(0, 11)),
                placeholder: `01000000000`
              })]
            }), (0, x.jsx)(`small`, {
              className: `global-demo-note`,
              children: localize(`Preview only. Use sample details; no information is submitted.`)
            })]
          }), e === 6 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`h1`, {
              children: localize(`Please agree to the required items for mobile identity verification.`)
            }), se(`mobile`)]
          }), e === 7 && (0, x.jsxs)(`div`, {
            className: `global-complete`,
            children: [(0, x.jsx)(`span`, {
              children: `✓`
            }), (0, x.jsx)(`h1`, {
              children: localize(`Registration complete`)
            }), (0, x.jsxs)(`p`, {
              children: [D ? `${i}님, 환영합니다.` : [`Welcome, `, i, `.`], (0, x.jsx)(`br`, {}), D ? `홈 화면으로 이동합니다…` : `Opening your home screen…`]
            })]
          })]
        })
      }), (0, x.jsx)(`footer`, {
        className: `global-footer`,
        children: g ? (0, x.jsx)(`button`, {
          className: `global-primary`,
          onClick: () => {
            g === `mo` ? p([!0, !0]) : h([!0, !0, !0, !0]), _(null);
          },
          children: localize(`Agree to all`)
        }) : (0, x.jsxs)(x.Fragment, {
          children: [e === 0 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`p`, {
              children: `선택 권한은 필요한 시점에 허용을 요청하며, 허용하지 않으셔도 앱을 사용할 수 있습니다.`
            }), (0, x.jsx)(`button`, {
              className: `global-primary`,
              onClick: ie,
              children: `확인`
            })]
          }), e === 2 && (0, x.jsxs)(x.Fragment, {
            children: [(0, x.jsx)(`button`, {
              className: `global-primary`,
              onClick: ie,
              children: D ? `시작하기` : `Start`
            }), (0, x.jsxs)(`div`, {
              className: `global-login`,
              children: [(0, x.jsx)(`span`, {
                children: D ? `이미 가입하셨나요?` : `You are already a member of Woori WON Global.`
              }), (0, x.jsx)(`button`, {
                onClick: () => T(!0),
                children: n === `한국어` ? `자동 로그인 ›` : `Auto Login ›`
              })]
            }), ![`English`, `한국어`].includes(n) && (0, x.jsxs)(`small`, {
              className: `global-demo-note`,
              children: [n, ` selected · English preview`]
            })]
          }), e === 3 && (0, x.jsx)(`button`, {
            className: `global-primary`,
            disabled: !f.every(Boolean),
            onClick: () => C(!0),
            children: localize(`Send message`)
          }), e === 5 && (0, x.jsx)(`button`, {
            className: `global-primary`,
            disabled: !registrationReady,
            onClick: ie,
            children: localize(`Next`)
          }), e === 6 && (0, x.jsx)(`button`, {
            className: `global-primary`,
            disabled: !m.every(Boolean),
            onClick: ie,
            children: localize(`Confirm`)
          })]
        })
      }), te && (0, x.jsx)(`div`, {
        className: `global-message-backdrop`,
        children: (0, x.jsxs)(`section`, {
          className: `global-message-sheet`,
          role: `dialog`,
          "aria-modal": `true`,
          "aria-label": localize(`Verification message preview`),
          children: [(0, x.jsxs)(`header`, {
            children: [(0, x.jsx)(`strong`, {
              children: localize(`New Message`)
            }), (0, x.jsx)(`button`, {
              "aria-label": localize(`Close message`),
              onClick: () => C(!1),
              children: `×`
            })]
          }), (0, x.jsxs)(`p`, {
            className: `global-message-to`,
            children: [localize(`To: `), (0, x.jsx)(`span`, {
              children: localize(`Woori Bank · Preview`)
            })]
          }), (0, x.jsxs)(`div`, {
            className: `global-sms-bubble`,
            children: [localize(`[Woori Bank] Verification message`), (0, x.jsx)(`br`, {}), `WON GLOBAL DEMO`]
          }), (0, x.jsx)(`p`, {
            className: `global-demo-note`,
            children: localize(`Message preview only. No SMS will be sent.`)
          }), (0, x.jsx)(`button`, {
            className: `global-primary`,
            onClick: () => {
              C(!1);
              t(5);
            },
            children: localize(`Send · Continue`)
          })]
        })
      })]
    });
  }
  const isGlobalMode = new URLSearchParams(window.location.search).get("mode") === "global";
  const bankingRoot = b.createRoot(document.getElementById(`root`));
  bankingRoot.render((0, x.jsx)(y.StrictMode, {
    children: isGlobalMode ? (0, x.jsx)(GlobalRegistration, {}) : (0, x.jsx)(BankingOnboarding, {})
  }));
  let faceLoginPending = false;
  let faceLoginConfirmed = false;
  document.addEventListener('click', event => {
    const button = event.target.closest('.global-login button, .welcome-content .login-link');
    if (!button || faceLoginConfirmed) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (faceLoginPending) return;
    faceLoginPending = true;
    const korean = button.textContent.includes('자동');
    const overlay = document.createElement('div');
    overlay.className = 'global-face-login';
    overlay.setAttribute('role', 'status');
    const face = document.createElement('div');
    face.className = 'global-face-scan';
    face.innerHTML = '<span class="face-id-eyes"></span><span class="face-id-nose"></span><span class="face-id-smile"></span><span class="face-id-success"></span>';
    face.setAttribute('aria-hidden', 'true');
    const title = document.createElement('h2');
    title.textContent = korean ? 'Face ID로 로그인' : 'Sign in with Face ID';
    const text = document.createElement('p');
    text.textContent = korean ? '자동 로그인 체험 중이에요' : 'Automatic login preview';
    overlay.append(face, title, text);
    document.body.append(overlay);
    window.setTimeout(() => {
      overlay.remove();
      faceLoginPending = false;
      faceLoginConfirmed = true;
      button.click();
      faceLoginConfirmed = false;
    }, 1800);
  }, true);
  let globalSmsAllowed = false;
  document.addEventListener('click', event => {
    const button = event.target.closest('.global-footer .global-primary');
    const root = button?.closest('.global-registration');
    if (!root || globalSmsAllowed || !root.querySelector('.global-checks') || !root.textContent.includes('mobile identity verification')) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (root.querySelector('.global-demo-sms')) return;
    const box = document.createElement('fieldset');
    box.className = 'demo-sms global-demo-sms';
    const legend = document.createElement('legend');
    legend.textContent = 'SMS 체험 인증 / SMS verification preview';
    const request = document.createElement('button');
    request.type = 'button';
    request.textContent = '인증번호 요청 / Request code';
    const note = document.createElement('p');
    const input = document.createElement('input');
    input.placeholder = '6자리 인증번호 / 6-digit code';
    input.inputMode = 'numeric';
    input.maxLength = 6;
    input.hidden = true;
    const verify = document.createElement('button');
    verify.type = 'button';
    verify.textContent = '인증 확인 / Verify';
    verify.hidden = true;
    let expires = 0;
    request.onclick = () => {
      expires = Date.now() + 180000;
      note.textContent = '체험번호 / Demo code 123456 · 3분 / 3 minutes';
      input.hidden = false;
      verify.hidden = false;
      input.value = '';
    };
    verify.onclick = () => {
      if (Date.now() > expires) {
        note.textContent = '인증번호를 다시 요청해 주세요 / Request a new code';
        return;
      }
      if (input.value !== '123456') {
        note.textContent = '123456을 입력해 주세요 / Enter 123456';
        return;
      }
      globalSmsAllowed = true;
      button.click();
      globalSmsAllowed = false;
    };
    box.append(legend, request, note, input, verify);
    root.querySelector('.global-content').append(box);
    box.scrollIntoView({
      block: 'center'
    });
  }, true);
  document.addEventListener('click', event => {
    if (event.target.closest('.global-transfer-banner, .global-home-tiles > button')) {
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  }, true);
  return () => bankingRoot.unmount();
}

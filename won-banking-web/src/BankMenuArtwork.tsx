import { createElement } from 'react'
const icons: Record<string, [string, Record<string, unknown>][] > = {
  "settings": [
    [
      "path",
      {
        "d": "M10 3.8c.8-1.6 3.2-1.6 4 0l1.1 1.8c.4.6 1 .9 1.7.9l2.1.1c1.8.1 3 2.1 2.1 3.7l-1 1.8a2 2 0 0 0 0 1.8l1 1.8c.9 1.6-.3 3.6-2.1 3.7l-2.1.1c-.7 0-1.3.3-1.7.9L14 22c-.8 1.3-3.2 1.3-4 0l-1.1-1.6c-.4-.6-1-.9-1.7-.9l-2.1-.1c-1.8-.1-3-2.1-2.1-3.7l1-1.8a2 2 0 0 0 0-1.8l-1-1.8c-.9-1.6.3-3.6 2.1-3.7l2.1-.1c.7 0 1.3-.3 1.7-.9z",
        "fill": "none",
        "stroke": "currentColor",
        "strokeWidth": 1.9,
        "strokeLinejoin": "round",
        "transform": "translate(1 0) scale(.92)"
      }
    ],
    [
      "circle",
      {
        "cx": 12,
        "cy": 12,
        "r": 3.15,
        "fill": "none",
        "stroke": "currentColor",
        "strokeWidth": 1.8
      }
    ]
  ],
  "security": [
    [
      "path",
      {
        "d": "M12 1.6 21 5v7c0 4.9-3.4 8.2-9 10.5C6.4 20.2 3 16.9 3 12V5z",
        "fill": "#258aef"
      }
    ],
    [
      "path",
      {
        "d": "M14.1 10a2.1 2.1 0 1 0-3.1 1.85v2.75a1 1 0 0 0 2 0v-2.75A2.1 2.1 0 0 0 14.1 10Z",
        "fill": "#fff"
      }
    ]
  ],
  "certificate": [
    [
      "rect",
      {
        "x": 3,
        "y": 2,
        "width": 15,
        "height": 18,
        "rx": 3.7,
        "fill": "#4cc5d9"
      }
    ],
    [
      "path",
      {
        "d": "M6 6h8M6 9h4",
        "stroke": "#bdf3f9",
        "strokeWidth": 1.6,
        "strokeLinecap": "round"
      }
    ],
    [
      "path",
      {
        "d": "m13 16-1 7 3-1 3 1-1-7",
        "fill": "#157d94"
      }
    ],
    [
      "circle",
      {
        "cx": 15.5,
        "cy": 15,
        "r": 4.7,
        "fill": "#1a8da4"
      }
    ],
    [
      "path",
      {
        "d": "m15.5 12.5.75 1.42 1.6.24-1.15 1.12.27 1.59-1.47-.75-1.47.75.27-1.59-1.15-1.12 1.6-.24z",
        "fill": "#fff"
      }
    ]
  ],
  "exchange": [
    [
      "rect",
      {
        "x": 7,
        "y": 2,
        "width": 10,
        "height": 4,
        "rx": 1.2,
        "fill": "#927ed8"
      }
    ],
    [
      "path",
      {
        "d": "M7 6.5h10l2.4 3.4a8 8 0 0 1 1.6 4.8v3.9a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3v-3.9a8 8 0 0 1 1.6-4.8z",
        "fill": "#927ed8"
      }
    ],
    [
      "path",
      {
        "d": "M8 6.5h8",
        "stroke": "#b7a9eb",
        "strokeWidth": 1.4,
        "strokeLinecap": "round"
      }
    ],
    [
      "path",
      {
        "d": "M12 10v7m2-5.6h-2.9a1 1 0 0 0 0 2h1.8a1 1 0 1 1 0 2H10",
        "fill": "none",
        "stroke": "#fff",
        "strokeWidth": 1.25,
        "strokeLinecap": "round"
      }
    ]
  ],
  "advisor": [
    [
      "circle",
      {
        "cx": 12,
        "cy": 12,
        "r": 10.5,
        "fill": "#8ea5c7"
      }
    ],
    [
      "circle",
      {
        "cx": 12,
        "cy": 8.6,
        "r": 3,
        "fill": "#fff"
      }
    ],
    [
      "ellipse",
      {
        "cx": 12,
        "cy": 15.4,
        "rx": 4.7,
        "ry": 2.1,
        "fill": "#fff"
      }
    ]
  ],
  "id": [
    [
      "rect",
      {
        "x": 9,
        "y": 2,
        "width": 11,
        "height": 20,
        "rx": 2.6,
        "fill": "#45a1e8",
        "transform": "rotate(15 15 12)"
      }
    ],
    [
      "rect",
      {
        "x": 10.2,
        "y": 3.3,
        "width": 8.2,
        "height": 17,
        "rx": 1.8,
        "fill": "#ddecff",
        "transform": "rotate(15 15 12)"
      }
    ],
    [
      "rect",
      {
        "x": 2,
        "y": 8,
        "width": 13.3,
        "height": 9.5,
        "rx": 1.3,
        "fill": "#9bd4fb",
        "transform": "rotate(-14 9 12)"
      }
    ],
    [
      "circle",
      {
        "cx": 10.5,
        "cy": 11.1,
        "r": 1.55,
        "fill": "#4a9ddd"
      }
    ],
    [
      "path",
      {
        "d": "M8.1 14.7a2.55 2.55 0 0 1 5 0M4.4 12h1.6m-1.6 1.8H6",
        "fill": "none",
        "stroke": "#4a9ddd",
        "strokeWidth": 1,
        "strokeLinecap": "round"
      }
    ]
  ],
  "honey": [
    [
      "path",
      {
        "d": "m11 1 8.3 4.1 3.4 7.2-4.1 8.2-8 2.5-7.5-4.5L1 10.1l4.3-6.7z",
        "fill": "#a97437"
      }
    ],
    [
      "path",
      {
        "d": "m10.8 1.4 8 3.9 3.2 7.2-4.3 7.3-7.2 2.1-6.9-4L1.9 10l4-6.1z",
        "fill": "#ffe5a7"
      }
    ],
    [
      "path",
      {
        "d": "m10.8 3.5 6.6 3.1 2.5 5.8-3.5 5.9-5.8 1.6-5.6-3.1-1.5-6.5 3.2-4.8z",
        "fill": "#eeb456",
        "stroke": "#f8cc75",
        "strokeWidth": 1
      }
    ],
    [
      "path",
      {
        "d": "m9.2 16.4 1.7-8.5h2.4c2.8 0 2.9 4.2-.3 4.2h-2.7",
        "stroke": "#fff7da",
        "strokeWidth": 1.85,
        "strokeLinecap": "round",
        "strokeLinejoin": "round",
        "fill": "none"
      }
    ]
  ]
}
export default function BankMenuArtwork({kind}:{kind:string}) { return <svg viewBox="0 0 24 24" className="bank-menu-artwork" data-icon={kind} aria-hidden="true">{icons[kind].map(([tag,props],index)=>createElement(tag,{...props,key:index}))}</svg> }

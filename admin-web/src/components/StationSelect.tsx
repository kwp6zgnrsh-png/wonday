import { useEffect, useId, useRef, useState } from "react";
import Icon from "./Icon";
import { stations } from "../demo/stations";

const options = [
  { code: "all", name: "전체 관측소" },
  ...stations,
];

export default function StationSelect({ value, onChange }: {
  value: string;
  onChange: (value: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [active, setActive] = useState(0);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const search = useRef<HTMLInputElement>(null);
  const listId = useId();
  const shown = options.filter((option) => `${option.name} ${option.code}`.includes(query.trim()));
  const selected = options.find((option) => option.code === value);

  useEffect(() => {
    if (!open) return;
    search.current?.focus();
    const dismiss = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", dismiss);
    return () => document.removeEventListener("pointerdown", dismiss);
  }, [open]);

  useEffect(() => {
    if (open) document.getElementById(`${listId}-${active}`)?.scrollIntoView({ block: "nearest" });
  }, [active, query, open, listId]);

  function choose(code: string) {
    onChange(code);
    setOpen(false);
    trigger.current?.focus();
  }

  return (
    <div className="station-picker" ref={root}>
      <button
        className="station-picker-trigger"
        ref={trigger}
        aria-label={`수집률 관측소 선택 · ${selected?.name ?? "전체 관측소"}`}
        aria-expanded={open}
        aria-haspopup="listbox"
        aria-controls={open ? listId : undefined}
        onClick={() => {
          setQuery("");
          setActive(Math.max(0, options.findIndex((option) => option.code === value)));
          setOpen(!open);
        }}
      >
        <Icon name="pin" size={16} />
        <span>{selected?.name ?? "전체 관측소"}</span>
        <Icon name="chevron" size={14} />
      </button>
      {open && (
        <div className="station-picker-panel" onKeyDown={(event) => {
          if (event.key === "Escape") {
            event.preventDefault();
            setOpen(false);
            trigger.current?.focus();
          }
          if (event.key === "Tab") {
            setOpen(false);
            trigger.current?.focus();
          }
        }}>
          <div className="station-picker-heading"><strong>관측소 선택</strong><span>{stations.length}개 관측소</span></div>
          <label className="station-picker-search">
            <Icon name="search" size={17} />
            <input
              ref={search}
              role="combobox"
              aria-label="관측소 검색"
              aria-expanded={true}
              aria-controls={listId}
              aria-autocomplete="list"
              aria-activedescendant={shown[active] ? `${listId}-${active}` : undefined}
              placeholder="지역명 또는 관측소 검색"
              value={query}
              onChange={(event) => { setQuery(event.target.value); setActive(0); }}
              onKeyDown={(event) => {
                if (event.key === "ArrowDown") {
                  event.preventDefault();
                  setActive((index) => Math.max(0, Math.min(index + 1, shown.length - 1)));
                }
                if (event.key === "ArrowUp") {
                  event.preventDefault();
                  setActive((index) => Math.max(0, index - 1));
                }
                if (event.key === "Enter" && shown[active]) {
                  event.preventDefault();
                  choose(shown[active].code);
                }
              }}
            />
          </label>
          <div className="station-picker-options" role="listbox" id={listId} aria-label="관측소 목록">
            {shown.map((option, index) => (
              <button
                key={option.code}
                id={`${listId}-${index}`}
                role="option"
                aria-selected={value === option.code}
                tabIndex={-1}
                className={index === active ? "highlighted" : ""}
                onMouseEnter={() => setActive(index)}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => choose(option.code)}
              >
                <span>{option.name}</span>
                {value === option.code && <Icon name="check" size={17} />}
              </button>
            ))}
          </div>
          {!shown.length && <p className="station-picker-empty" role="status">검색한 관측소가 없습니다.</p>}
        </div>
      )}
    </div>
  );
}

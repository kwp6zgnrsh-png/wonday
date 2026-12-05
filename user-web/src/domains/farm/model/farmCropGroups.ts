export type CropOption = Readonly<{code: string; name: string}>;
export function groupFarmCrops(crops: readonly CropOption[]) {
  const families = new Map<string, CropOption[]>();
  for (const crop of crops) {
    const key = /^[A-Z]{2}[0-9A-Z]{14}$/.test(crop.code) ? crop.code.slice(0, 8) : crop.code;
    const items = families.get(key) ?? [];
    items.push(crop); families.set(key, items);
  }
  return [...families].map(([key, items]) => {
    const names = items.map(item => item.name.replace(/\([^)]*\)/g, "").trim());
    const shortest = [...names].sort((a,b) => a.length-b.length)[0];
    let label = shortest;
    outer: for (let length=shortest.length; length>=2; length--) {
      for (let start=0; start<=shortest.length-length; start++) {
        const part=shortest.slice(start,start+length);
        if (names.every(name=>name.includes(part))) { label=part; break outer; }
      }
    }
    return {key, label, items: [...items].sort((a,b)=>a.name.localeCompare(b.name,"ko"))};
  }).sort((a,b)=>a.label.localeCompare(b.label,"ko"));
}

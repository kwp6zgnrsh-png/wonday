import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { after, test } from "node:test";
import { viteServer } from "./support.mjs";
const vite = await viteServer(); after(() => vite.close());
const codes = await vite.ssrLoadModule("/src/lib/agriculturalCodes.ts");
const source = async name => JSON.parse(await readFile(new URL(`../../farm-api/src/main/resources/reference/${name}`, import.meta.url), "utf8"));

test("관리자 화면의 작목·작업 코드표는 농업 서버 코드표와 같음", async () => {
  assert.deepEqual({ ...codes.cropNames }, await source("crop-codes.json"));
  assert.deepEqual({ ...codes.workTypeNames }, await source("work-type-codes.json"));
});
test("등록 코드는 이름, 미등록 코드는 원래 코드를 그대로 표시", () => {
  assert.equal(codes.cropLabel("VC02100100100102"), "노지가을배추");assert.equal(codes.workTypeLabel("0058"), "수확");
  assert.equal(codes.cropLabel("CABBAGE"), "CABBAGE (미등록 코드)");assert.equal(codes.workTypeLabel(null), "—");
});

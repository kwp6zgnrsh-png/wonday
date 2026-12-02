import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
import {test} from "node:test";
test("공개 동의서의 Markdown 링크는 배포 public 파일에 실제 원문으로 포함된다",async()=>{
 const html=await readFile(new URL('../public/platform-link-privacy-consent.html',import.meta.url),'utf8');
 for(const file of ["PLATFORM_LINK_PRIVACY_CONSENT_DRAFT.md","LEGAL_BASIS_AND_PRIVACY_REVIEW.md"]){
  assert.ok(html.includes(file));
  const served=await readFile(new URL('../public/'+file,import.meta.url),'utf8');
  const source=await readFile(new URL('../../worker/docs/insurance/'+file,import.meta.url),'utf8');
  assert.equal(served,source);assert.ok(served.startsWith('#'));assert.ok(!served.startsWith('<!doctype'));
 }
});

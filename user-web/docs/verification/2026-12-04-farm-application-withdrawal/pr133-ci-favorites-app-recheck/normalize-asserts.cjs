const fs=require("fs");
function args(s,i){const out=[];let depth=0,cur="",q=null;for(;i<s.length;i++){const c=s[i];if(q){cur+=c;if(c==="\\"){cur+=s[++i];continue;}if(c===q)q=null;continue;}if(c==='"'||c==="'"||c==="`"){q=c;cur+=c;continue;}if("([{".includes(c)){depth++;cur+=c;continue;}if(")]}".includes(c)){if(depth===0){out.push(cur.trim());return [out,i];}depth--;cur+=c;continue;}if(c===","&&depth===0){out.push(cur.trim());cur="";continue;}cur+=c;}throw new Error("unbalanced");}
function norm(src){let r="",i=0;const re=/assert\.(equal|notEqual|ok)\(/g;let m;while((m=re.exec(src))){r+=src.slice(i,m.index);const [a,end]=args(src,m.index+m[0].length);let out;
 if(m[1]==="ok"){const t=a[0];const mm=t.match(/^(.*?)\s*(===|!==)\s*(.*)$/s);out=mm&&!/&&|\|\|/.test(t)?`OK<${mm[1].trim()}|${mm[2]}|${mm[3].trim()}|${a[1]??""}>`:`assert.ok(${a.join(", ")})`;}
 else out=`OK<${a[0]}|${m[1]==="equal"?"===":"!=="}|${a[1]}|${a[2]??""}>`;
 r+=out;i=end+1;re.lastIndex=i;}return r+src.slice(i);}
const [fa,fb,oa,ob]=process.argv.slice(2);const rd=f=>fs.readFileSync(f,"utf8").split(String.fromCharCode(13)).join("");
fs.writeFileSync(oa,norm(rd(fa)));fs.writeFileSync(ob,norm(rd(fb)));

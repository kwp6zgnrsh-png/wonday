"""Sync the STEP12 Markdown into the existing designed HTML. Standard library only."""
from pathlib import Path
import importlib.util
import re

HERE=Path(__file__).resolve().parent

def main():
    spec=importlib.util.spec_from_file_location('guide_renderer',HERE.parent/'step10/build_guide.py')
    renderer=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(renderer)
    source=(HERE/'NOTION.md').read_text(encoding='utf-8')
    rendered=renderer.render(source)
    rendered=re.sub(r'^<header>.*?</header>\s*','',rendered,flags=re.S)
    rendered=re.sub(r'<(/?)h([3-5])>',lambda m:'<'+m[1]+'h'+str(int(m[2])-1)+'>',rendered)
    rendered=rendered.replace('<table>','<div class="table-wrap" tabindex="0" role="region" aria-label="계산 기준 및 금액표"><table>').replace('</table>','</table></div>')
    rendered=rendered.replace('<th>','<th scope="col">')
    ids=['jeju','basis','unit','subsidy','scale','growth','risk','sources']
    headings=re.findall(r'<h2>(.*?)</h2>',rendered)
    assert len(headings)==len(ids), (len(headings),len(ids))
    pieces=re.split(r'(?=<h2>)',rendered)
    sections=[];index=0
    for piece in pieces:
        if piece.startswith('<h2>'):
            sections.append('<section id="'+ids[index]+'">'+piece+'</section>')
            index+=1
        elif piece.strip():sections.append(piece)
    p=HERE/'STEP12_INSURANCE_PROFITABILITY.html'
    template=p.read_text(encoding='utf-8')
    main_match=re.search(r'<main id="document">(.*?)</main>',template,re.S)
    assert main_match
    overview=main_match[1].split('<section',1)[0].rstrip()
    template=template[:main_match.start(1)]+overview+'\n'+'\n'.join(sections)+template[main_match.end(1):]
    nav='<nav aria-label="문서 목차"><b>CONTENTS</b><a href="#document">핵심 결과</a>'
    nav+=''.join('<a href="#'+i+'">'+h+'</a>' for i,h in zip(ids,headings))+'</nav>'
    template,n=re.subn(r'<nav\b[^>]*>.*?</nav>',lambda m:nav,template,count=1,flags=re.S)
    assert n==1
    p.write_text(template,encoding='utf-8',newline='\n')
    print('STEP12 HTML synchronized:',len(ids),'sections')

if __name__=='__main__':main()

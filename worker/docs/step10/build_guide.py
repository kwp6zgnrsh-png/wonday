"""Build the printable HTML and sync the admin guide. Python standard library only."""
from pathlib import Path
import html
import re

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]


def inline(s):
    s = html.escape(s)
    s = re.sub(r'\[([^\]]+)\]\((https?://[^\s)]+)\)', r'<a href="\2">\1</a>', s)
    s = re.sub(r'\*\*([^*]+)\*\*', r'<strong>\1</strong>', s)
    return re.sub(r'`([^`]+)`', r'<code>\1</code>', s)


def render(source):
    parts = source.strip().split('\n\n', 3)
    result = [f'<header><h1>{inline(parts[0])}</h1><p>{inline(parts[1])}</p><p class="version">{inline(parts[2])}</p></header>']
    lines = parts[3].splitlines()
    i = 0
    while i < len(lines):
        line = lines[i].strip()
        if not line:
            i += 1
            continue
        if line.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].strip().startswith('|'):
                row = [x.strip() for x in lines[i].strip().strip('|').split('|')]
                if not all(re.fullmatch(r':?-{3,}:?', x) for x in row):
                    rows.append(row)
                i += 1
            result.append('<table><thead><tr>' + ''.join('<th>'+inline(x)+'</th>' for x in rows[0]) + '</tr></thead><tbody>')
            result.extend('<tr>'+''.join('<td>'+inline(x)+'</td>' for x in row)+'</tr>' for row in rows[1:])
            result.append('</tbody></table>')
            continue
        heading = re.match(r'^(#{1,3})\s+(.*)', line)
        if heading:
            level = len(heading[1])+1
            result.append(f'<h{level}>{inline(heading[2])}</h{level}>')
        elif re.fullmatch('-{3,}', line):
            result.append('<hr>')
        elif re.match(r'^(?:-|\d+\.)\s', line):
            tag = 'ul' if line.startswith('-') else 'ol'
            result.append('<'+tag+'>')
            while i < len(lines) and re.match(r'^(?:-|\d+\.)\s', lines[i]):
                result.append('<li>'+inline(re.sub(r'^(?:-|\d+\.)\s+', '', lines[i]))+'</li>')
                i += 1
            result.append('</'+tag+'>')
            continue
        else:
            para = [line]
            while i+1 < len(lines) and lines[i+1].strip() and not re.match(r'^(?:#|\||-|\d+\.)', lines[i+1]):
                i += 1
                para.append(lines[i].strip())
            result.append('<p>'+inline(' '.join(para))+'</p>')
        i += 1
    return '\n'.join(result)


def main():
    source = (HERE/'MAINTENANCE_GUIDE.md').read_text(encoding='utf-8')
    css = '''
@page { size: Letter; margin: 1in; }
* { box-sizing: border-box; }
body { font-family: "Times New Roman", "Malgun Gothic", sans-serif; font-size:12pt; line-height:1.35; color:#171717; margin:0 auto; max-width:6.5in; word-break:normal; overflow-wrap:anywhere; }
h1 { font-size:19pt; line-height:1.4; margin:0 0 12pt; }
h2 { font-size:15pt; margin:20pt 0 10pt; }
h3,h4 { font-size:12pt; margin:14pt 0 7pt; }
h1,h2,h3,h4 { break-after:avoid; }
p { margin:0 0 8pt; orphans:3; widows:3; }
header { margin-bottom:16pt; } .version { color:#555; font-size:10pt; }
table { border-collapse:collapse; width:100%; table-layout:fixed; margin:9pt 0 13pt; font-size:10.5pt; line-height:1.35; }
th,td { border:1px solid #c7ced6; padding:6pt; text-align:left; vertical-align:top; }
th { background:#e8edf2; font-weight:bold; } tr { break-inside:avoid; } thead { display:table-header-group; }
ul,ol { padding-left:19pt; margin:5pt 0 10pt; } li { margin:0 0 6pt; }
hr { border:0; border-top:1px solid #c7ced6; margin:16pt 0; }
a { color:#204d74; text-decoration:underline; } code { font-size:10pt; }
@media screen { body { padding:30px 0; } }
'''
    document = '<!doctype html>\n<html lang="ko"><head><meta charset="utf-8"><title>STEP10 날씨보험 모델 유지보수 가이드</title><style>'+css+'</style></head><body>'+render(source)+'</body></html>\n'
    (HERE/'MAINTENANCE_GUIDE.html').write_text(document,encoding='utf-8',newline='\n')
    (REPO/'admin-web/src/content/model-maintenance-guide.md').write_text(source,encoding='utf-8',newline='\n')
    print('HTML and admin Markdown synchronized')


if __name__ == '__main__':
    main()

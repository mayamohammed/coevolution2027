import csv,json,sys,xml.etree.ElementTree as ET
from pathlib import Path
root=Path(sys.argv[1])
cases=json.loads((root/'scenarios.json').read_text())
def tree(path):
    def flatten(node):
        return node.tag,dict(node.attrib),(node.text or '').strip(),[flatten(x) for x in node]
    return flatten(ET.parse(path).getroot())
runs={}
for group in {case['group'] for case in cases}:
    report,= (root/group).glob('xmi_report*.json')
    result=json.loads(report.read_text())
    rows=result['migration']['files']
    assert len(rows)==len({x['input'] for x in rows})
    runs[group]={x['input']:x for x in rows}
rows=[]
for case in cases:
    group=case['group']
    result=runs[group][case['file']]
    published=root/group/'output'/case['file'].replace('.xmi','_v2.xmi')
    if case['error']:
        success=not result['success'] and case['error'] in result.get('error','') and not published.exists()
        observed='Rejet : '+result['error'].splitlines()[0] if not result['success'] else 'Accepté et publié'
    else:
        success=result['success'] and published.is_file() and tree(published)==tree(root/group/'expected'/case['file'])
        observed=('Sortie conforme aux attentes' if success else 'Sortie différente des valeurs attendues') if result['success'] else 'Rejet : '+result['error'].splitlines()[0]
    row=(case['id'],group,case['title'],'PASS' if success else 'FAIL',observed,result['durationMs'])
    rows.append(row)
    print(f'{row[0]:02} {row[3]} {row[2]}'+(f' — {row[4]}' if not success else ''))
assert len(rows) == 33
with (root/'resultats.csv').open('w',encoding='utf-8',newline='') as file:
    writer=csv.writer(file)
    writer.writerow(['id','groupe','scenario','resultat','observation','duree_ms'])
    writer.writerows(rows)
print(f'{sum(row[3]=="PASS" for row in rows)}/{len(rows)} conformes')

if any(row[3] != "PASS" for row in rows):
    raise SystemExit(1)

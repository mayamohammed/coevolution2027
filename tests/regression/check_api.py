import json,sys
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request,urlopen
host = sys.argv[1]
def request(path,data=None):
    req=Request(host+path,data=None if data is None else json.dumps(data).encode(),headers={'Content-Type':'application/json'})
    try:
        with urlopen(req,timeout=10) as r:return r.status,json.load(r)
    except HTTPError as e:return e.code,json.load(e)
meta=request('/model/info')[1]
keys=meta['features']
hospital=[3,4,1,1,0,9,12,3,3,0,0,2,3,1,1,0,0,0,0,0,0]
named=dict(zip(keys,hospital))
def body(path,obj): return request(path,obj)
cases=[
 ('health',200,*request('/health')),
 ('model-info',200,*request('/model/info')),
 ('predict-named',200,*body('/predict',named)),
 ('predict-vector',200,*body('/predict',{'features':hospital})),
 ('batch-valid',200,*body('/predict/batch',{'pairs':[named,{'features':hospital}]})),
 ('named-missing',400,*body('/predict',{})),
 ('vector-short',400,*body('/predict',{'features':[1]})),
 ('invalid-number',400,*body('/predict',{'features':['abc']+hospital[1:]})),
 ('vector-null',400,*body('/predict',{'features':None})),
 ('batch-element-incomplete',400,*body('/predict/batch',{'pairs':[{}]})),
 ('batch-vector-short',400,*body('/predict/batch',{'pairs':[{'features':[1]}]})),
 ('batch-empty',400,*body('/predict/batch',{'pairs':[]})),
]
by_name={c[0]:c[-1] for c in cases}
assert len(keys)==21 and len(set(keys))==21
assert by_name['predict-vector']==by_name['predict-named']
assert by_name['predict-vector']['prediction']=='MIXED'
assert by_name['predict-vector']['features_received']==named
assert all(r['prediction']=='MIXED' for r in by_name['batch-valid']['results'])
assert by_name['predict-vector']['confidence']==by_name['predict-vector']['top3'][0]['confidence']
destination=Path(sys.argv[2])
destination.write_text(json.dumps([dict(test=n,expected=e,http=s,response=r) for n,e,s,r in cases],indent=2,ensure_ascii=False))
for n,e,s,_ in cases: print(f'{n}: {s} (attendu {e})')

failed = [name for name, expected, status, _ in cases if expected != status]
if failed:
    raise SystemExit("Unexpected HTTP status: " + ", ".join(failed))
print(f"{len(cases)}/{len(cases)} API checks passed")

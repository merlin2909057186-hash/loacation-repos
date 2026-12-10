"""Package OpenFreeMap tiles around Shanghai's Bund for first launch and offline use."""
import concurrent.futures
import gzip
import json
import math
import os
import pathlib
import tempfile
import time
import subprocess

root = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/assets/data'
def download(url):
    return subprocess.check_output(['curl', '--noproxy', '*', '-fsSL', '--max-time', '35', url])
tilejson = json.loads(download('https://tiles.openfreemap.org/planet'))
url = tilejson['tiles'][0]

def fetch(tile):
    z,x,y = tile
    dest = root / 'tiles' / str(z) / str(x) / (str(y) + '.pbf')
    if dest.exists():
        return True
    for attempt in range(3):
        try:
            source = url.format(z=z,x=x,y=y)
            data = download(source)
            if data.startswith(b'\x1f\x8b'):
                data = gzip.decompress(data)
            if not data or data.startswith(b'<'):
                raise ValueError('invalid tile')
            dest.parent.mkdir(parents=True,exist_ok=True)
            dest.write_bytes(data)
            return True
        except Exception as error:
            if attempt == 2:
                print(tile,str(error),flush=True)
    return False

tiles = []
for z,radius in [(14,1),(13,1),(12,1),(11,0),(10,0)]:
    n=2**z
    cx=int((121.49049+180)/360*n)
    cy=int((1-math.asinh(math.tan(math.radians(31.23961)))/math.pi)*n/2)
    tiles.extend((z,x,y) for x in range(cx-radius,cx+radius+1) for y in range(cy-radius,cy+radius+1))
with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
    good = [list(t) for t,ok in zip(tiles,pool.map(fetch,tiles)) if ok]
(root/'tiles.js').write_text('const offlineTiles=new Set('+json.dumps(['/'.join(map(str,t)) for t in good])+');\nconst sampleSource='+json.dumps(url)+';',encoding='utf8')
print(len(good),'tiles',flush=True)
